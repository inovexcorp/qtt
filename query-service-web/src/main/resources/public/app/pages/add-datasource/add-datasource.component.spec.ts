import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { provideRouter, Router } from '@angular/router';
import { MatSnackBar } from '@angular/material/snack-bar';
import { of, throwError } from 'rxjs';
import { AddDatasourceComponent, datasourceIdValidator } from './add-datasource.component';
import { DatasourceService } from '../../core/services/datasource.service';
import { DatasourceLiveService } from '../../core/services/datasource-live.service';
import { FormControl } from '@angular/forms';

describe('datasourceIdValidator', () => {
  const check = (id: string, taken: string[] = []) => datasourceIdValidator(() => taken)(new FormControl(id, { nonNullable: true }));

  it('accepts URL-safe ids that are free', () => {
    expect(check('anzo-prod_2.eu')).toBeNull();
    expect(check('')).toBeNull(); // required says so
  });

  it('rejects other characters, dot segments and taken ids', () => {
    expect(check('anzo prod')).toEqual({ datasourceId: expect.any(String) });
    expect(check('a/b')).toEqual({ datasourceId: expect.any(String) });
    expect(check('..')).toEqual({ datasourceId: expect.any(String) });
    expect(check('prod', ['prod'])).toEqual({ taken: 'A datasource named prod already exists' });
  });
});

describe('AddDatasourceComponent', () => {
  let fixture: ComponentFixture<AddDatasourceComponent>;
  let router: Router;
  const snack = { open: vi.fn() };
  const api = { createDatasource: vi.fn(), testDatasource: vi.fn() };
  const live = { datasources: signal([{ dataSourceId: 'prod' }]), healthCheckEnabled: signal(true), refresh: vi.fn() };

  beforeEach(async () => {
    vi.clearAllMocks();
    live.datasources.set([{ dataSourceId: 'prod' }]);
    live.healthCheckEnabled.set(true);
    await TestBed.configureTestingModule({
      imports: [AddDatasourceComponent],
      providers: [
        provideRouter([]),
        { provide: MatSnackBar, useValue: snack },
        { provide: DatasourceService, useValue: api },
        { provide: DatasourceLiveService, useValue: live },
      ],
    }).compileComponents();
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(AddDatasourceComponent);
    fixture.detectChanges();
  });

  const page = () => fixture.componentInstance as any;
  const text = () => (fixture.nativeElement as HTMLElement).textContent!.replace(/\s+/g, ' ');
  const fill = (values: Record<string, unknown> = {}) => page().form.patchValue({
    dataSourceId: 'staging', url: 'https://gs.example', username: 'qtt', password: 'secret', ...values,
  });

  it('starts with the suggested timeout and header length, certificates validated, nothing unsaved', () => {
    expect(page().form.getRawValue()).toEqual(expect.objectContaining({
      timeOutSeconds: '30', maxQueryHeaderLength: '1024', validateCertificate: true,
    }));
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
    fill();
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);
  });

  it('says what is missing when Create is pressed too early, and sends nothing', async () => {
    fill({ dataSourceId: 'prod', password: '' });
    await page().create();
    fixture.detectChanges();
    expect(api.createDatasource).not.toHaveBeenCalled();
    expect(text()).toContain('Almost there.');
    expect(text()).toContain('A datasource named prod already exists');
    expect(text()).toContain('Enter the username and password QTT signs in with');
  });

  it('creates the datasource and opens its page', async () => {
    api.createDatasource.mockReturnValue(of({}));
    fill({ dataSourceId: ' staging ', validateCertificate: false });
    await page().create();
    expect(api.createDatasource).toHaveBeenCalledWith({
      dataSourceId: 'staging', url: 'https://gs.example', username: 'qtt', password: 'secret',
      timeOutSeconds: '30', maxQueryHeaderLength: '1024', validateCertificate: false,
    });
    expect(live.refresh).toHaveBeenCalled();
    expect(snack.open).toHaveBeenCalledWith('Created staging.', 'Close', expect.anything());
    expect(router.navigate).toHaveBeenCalledWith(['/datasources', 'config-datasource', 'staging']);
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(false);
  });

  it('shows why the server refused it, keeping what was entered', async () => {
    api.createDatasource.mockReturnValue(throwError(() =>
      new HttpErrorResponse({ status: 400, error: { error: 'Missing url' } })));
    fill();
    await page().create();
    fixture.detectChanges();
    expect(text()).toContain("The datasource wasn't created.");
    expect(router.navigate).not.toHaveBeenCalled();
    expect(fixture.componentInstance.hasUnsavedChanges()).toBe(true);
  });

  it('tests the connection, and forgets the result once a setting changes', () => {
    api.testDatasource.mockReturnValue(of({ status: 'error', message: 'Unauthorized' }));
    fill();
    page().runTest();
    fixture.detectChanges();
    expect(page().test()).toEqual({ state: 'error', message: 'Unauthorized' });
    expect(text()).toContain('Connection failed.');
    page().form.patchValue({ password: 'other' });
    expect(page().test().state).toBe('idle');
  });

  it('keeps a test result through live health updates', () => {
    api.testDatasource.mockReturnValue(of({ status: 'success' }));
    fill();
    page().runTest();
    expect(page().test()).toEqual({ state: 'success' });
    live.datasources.set([{ dataSourceId: 'prod', status: 'UP' } as any]);
    fixture.detectChanges();
    live.datasources.set([{ dataSourceId: 'prod', status: 'DOWN' } as any]);
    fixture.detectChanges();
    expect(page().test()).toEqual({ state: 'success' });
    expect(text()).toContain('Connection succeeded');
    // A new datasource elsewhere revalidates the name, which still leaves the tested settings alone
    live.datasources.set([{ dataSourceId: 'prod' }, { dataSourceId: 'other' }] as any);
    fixture.detectChanges();
    expect(page().test()).toEqual({ state: 'success' });
  });

  it('says when automated health checks are off', () => {
    expect(text()).not.toContain('Automated health checks are off.');
    live.healthCheckEnabled.set(false);
    fixture.detectChanges();
    expect(text()).toContain('Automated health checks are off.');
  });
});
