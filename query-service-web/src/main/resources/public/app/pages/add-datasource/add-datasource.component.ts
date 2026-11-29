import { ChangeDetectionStrategy, Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors, ValidatorFn, Validators }
  from '@angular/forms';
import { Router } from '@angular/router';
import { firstValueFrom, map } from 'rxjs';
import { MatButton, MatIconButton } from '@angular/material/button';
import { MatIcon } from '@angular/material/icon';
import { MatError, MatFormField, MatHint, MatLabel, MatSuffix } from '@angular/material/form-field';
import { MatInput } from '@angular/material/input';
import { MatSlideToggle } from '@angular/material/slide-toggle';
import { MatProgressSpinner } from '@angular/material/progress-spinner';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Datasources } from '../../core/models/datasources';
import { DatasourceService } from '../../core/services/datasource.service';
import { DatasourceLiveService } from '../../core/services/datasource-live.service';
import { saveErrorMessage } from '../../core/http-error-message';
import { HasUnsavedChanges, warnBeforeUnload } from '../../core/guards/unsaved-changes.guard';
import { ConnectionTest, ConnectionTestResultComponent } from '../datasources/form/connection-test-result.component';

/** Characters a datasource id may use: it is part of the datasource's URL in the app and the API. */
export const DATASOURCE_ID_PATTERN = /^[A-Za-z0-9._-]{1,128}$/;

const WHOLE_NUMBER = Validators.pattern(/^\d+$/);

/** A datasource id the server accepts and that isn't one of `taken()` (the server would overwrite that one). */
export function datasourceIdValidator(taken: () => readonly string[]): ValidatorFn {
  return (control: AbstractControl<string>): ValidationErrors | null => {
    const id = control.value.trim();
    if (!id) {
      return null; // Validators.required says so
    }
    if (!DATASOURCE_ID_PATTERN.test(id) || id === '.' || id === '..') {
      return { datasourceId: 'Use letters, digits, dots, dashes and underscores' };
    }
    return taken().includes(id) ? { taken: `A datasource named ${id} already exists` } : null;
  };
}

/**
 * A new datasource, on its own page laid out like a datasource's page: its name, then how QTT connects to it (the
 * same fields), with a connection test. Creating it opens its page. Leaving with something entered asks first.
 */
@Component({
  selector: 'app-add-datasource',
  templateUrl: './add-datasource.component.html',
  styleUrls: ['../datasources/form/datasource-form.scss', './add-datasource.component.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [ReactiveFormsModule, MatButton, MatIconButton, MatIcon, MatFormField, MatLabel, MatInput, MatSuffix,
    MatHint, MatError, MatSlideToggle, MatProgressSpinner, ConnectionTestResultComponent],
})
export class AddDatasourceComponent implements HasUnsavedChanges {
  private readonly api = inject(DatasourceService);
  // Provided by the datasources page, the parent of this one.
  private readonly live = inject(DatasourceLiveService, { optional: true });
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);

  readonly unsavedSubject = 'the new datasource';

  protected readonly form = new FormGroup({
    dataSourceId: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, datasourceIdValidator(() => this.takenIds())],
    }),
    url: new FormControl('', { nonNullable: true, validators: Validators.required }),
    username: new FormControl('', { nonNullable: true, validators: Validators.required }),
    password: new FormControl('', { nonNullable: true, validators: Validators.required }),
    // The defaults the user guide suggests
    timeOutSeconds: new FormControl('30', { nonNullable: true, validators: [Validators.required, WHOLE_NUMBER] }),
    maxQueryHeaderLength: new FormControl('1024', { nonNullable: true, validators: [Validators.required, WHOLE_NUMBER] }),
    validateCertificate: new FormControl(true, { nonNullable: true }),
  });
  private readonly initial = JSON.stringify(this.form.getRawValue());

  protected readonly hidePassword = signal(true);
  protected readonly test = signal<ConnectionTest>({ state: 'idle' });
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Create was pressed: say what is missing. */
  protected readonly attempted = signal(false);
  private created = false;
  /** The settings the current test result describes. */
  private tested: string | null = null;

  protected readonly healthCheckEnabled = computed(() => this.live?.healthCheckEnabled() ?? true);

  /** Re-evaluated on every form change (the form isn't a signal). */
  private readonly value = toSignal(this.form.valueChanges.pipe(map(() => this.form.getRawValue())),
    { initialValue: this.form.getRawValue() });
  protected readonly problems = computed(() => {
    this.value();
    const c = this.form.controls;
    const problems: string[] = [];
    if (c.dataSourceId.invalid) {
      problems.push(c.dataSourceId.errors?.['required'] ? 'Name the datasource'
        : c.dataSourceId.errors?.['datasourceId'] ?? c.dataSourceId.errors?.['taken']);
    }
    if (c.url.invalid) problems.push('Enter the Graph Studio URL');
    if (c.username.invalid || c.password.invalid) problems.push('Enter the username and password QTT signs in with');
    if (c.timeOutSeconds.invalid) problems.push('The timeout must be a whole number of seconds');
    if (c.maxQueryHeaderLength.invalid) problems.push('The max query header length must be a whole number');
    return problems;
  });

  /** Only the ids: the live list also changes with every health update, which shouldn't touch the form. */
  private readonly takenIdList = computed(() => this.takenIds(),
    { equal: (a, b) => a.length === b.length && a.every((id, i) => id === b[i]) });

  constructor() {
    // The list of taken ids may arrive after a name was typed
    effect(() => {
      this.takenIdList();
      untracked(() => this.form.controls.dataSourceId.updateValueAndValidity());
    });
    // A test result describes the settings it tested; editing them makes it stale. Revalidating (which also emits
    // valueChanges) doesn't change them, so compare the settings rather than reacting to every emission.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      const state = this.test().state;
      if ((state === 'success' || state === 'error') && JSON.stringify(this.payload()) !== this.tested) {
        this.test.set({ state: 'idle' });
      }
    });
    warnBeforeUnload(() => this.hasUnsavedChanges());
  }

  hasUnsavedChanges(): boolean {
    return !this.created && JSON.stringify(this.form.getRawValue()) !== this.initial;
  }

  private takenIds(): string[] {
    return (this.live?.datasources() ?? []).map(d => d.dataSourceId);
  }

  protected runTest(): void {
    const settings = this.payload();
    this.tested = JSON.stringify(settings);
    this.test.set({ state: 'testing' });
    this.api.testDatasource(settings).subscribe({
      next: response => this.test.set(response?.status === 'success'
        ? { state: 'success' }
        : { state: 'error', message: response?.message || 'The server gave no reason.' }),
      error: error => this.test.set({ state: 'error', message: saveErrorMessage(error) }),
    });
  }

  protected async create(): Promise<void> {
    this.attempted.set(true);
    this.form.markAllAsTouched();
    if (this.form.invalid || this.saving()) {
      return;
    }
    const datasource = this.payload();
    this.saving.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(this.api.createDatasource(datasource), { defaultValue: null });
      this.created = true;
      this.snackBar.open(`Created ${datasource.dataSourceId}.`, 'Close', { duration: 5000 });
      this.live?.refresh();
      await this.router.navigate(['/datasources', 'config-datasource', datasource.dataSourceId]);
    } catch (error) {
      this.error.set(saveErrorMessage(error));
    } finally {
      this.saving.set(false);
    }
  }

  protected cancel(): void {
    void this.router.navigate(['/datasources']);
  }

  private payload(): Datasources {
    const value = this.form.getRawValue();
    return {
      dataSourceId: value.dataSourceId.trim(),
      url: value.url.trim(),
      username: value.username,
      password: value.password,
      timeOutSeconds: value.timeOutSeconds,
      maxQueryHeaderLength: value.maxQueryHeaderLength,
      validateCertificate: value.validateCertificate,
    } as Datasources;
  }
}
