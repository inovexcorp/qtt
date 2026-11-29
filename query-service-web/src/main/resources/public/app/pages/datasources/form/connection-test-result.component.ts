import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { MatIcon } from '@angular/material/icon';

/** Where a connection test stands; `message` says why it failed. */
export interface ConnectionTest {
  state: 'idle' | 'testing' | 'success' | 'error';
  message?: string;
}

/**
 * The outcome of testing a datasource's connection settings, under the button that ran the test: nothing while idle
 * or running, then success or the server's reason for failing. Announced to screen readers as it changes.
 */
@Component({
  selector: 'qtt-connection-test-result',
  styleUrls: ['./connection-test-result.component.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [MatIcon],
  template: `
    <div aria-live="polite">
      @switch (test().state) {
        @case ('success') {
          <div class="ds-test ds-test--success" animate.enter="ds-reveal" animate.leave="ds-conceal">
            <mat-icon aria-hidden="true">check_circle</mat-icon>
            <p><strong>Connection succeeded.</strong> QTT signed in and read the server's graphmarts with these settings.</p>
          </div>
        }
        @case ('error') {
          <div class="ds-test ds-test--error" animate.enter="ds-reveal" animate.leave="ds-conceal">
            <mat-icon aria-hidden="true">error_outline</mat-icon>
            <div>
              <p><strong>Connection failed.</strong></p>
              <p class="ds-test__message">{{ test().message }}</p>
            </div>
          </div>
        }
      }
    </div>
  `,
})
export class ConnectionTestResultComponent {
  readonly test = input.required<ConnectionTest>();
}
