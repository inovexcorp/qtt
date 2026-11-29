import { Component, ChangeDetectionStrategy } from '@angular/core';
import { BreadcrumbComponent, BreadcrumbItemDirective } from 'xng-breadcrumb';
import { MatToolbar } from '@angular/material/toolbar';
import { MatIcon } from '@angular/material/icon';

/** What a route's breadcrumb carries besides its label: `data: { breadcrumb: { label, info: { icon } } }`. */
export interface CrumbInfo {
    /** Material icon of the section, as in the side nav. */
    icon?: string;
}

/**
 * The toolbar breadcrumb, labelled from route data. Pages showing one datasource or route label their crumb with its
 * name (see shared/breadcrumb-label.ts). Crumbs that link back up the trail lead with a back arrow; a section page's
 * own crumb shows its side-nav icon.
 */
@Component({
    selector: 'app-qs-breadcrumb',
    templateUrl: './qs-breadcrumb.component.html',
    styleUrls: ['./qs-breadcrumb.component.scss'],
    changeDetection: ChangeDetectionStrategy.Eager,
    imports: [MatToolbar, MatIcon, BreadcrumbComponent, BreadcrumbItemDirective]
})
export class QsBreadcrumbComponent {
    crumbIcon(info: unknown): string | undefined {
        return (info as CrumbInfo | undefined)?.icon;
    }
}
