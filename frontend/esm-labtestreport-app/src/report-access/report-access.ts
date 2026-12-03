import type { LoggedInUser } from '@openmrs/esm-framework';

/**
 * Who may open which report. The Reports page uses these rules to choose which tiles to show,
 * and every report page checks them again, because a page can be opened by typing its URL.
 *
 * - stock: the Stock Reports page and every report under it
 * - programmatic: the clinical, patient-activity and nutrition reports
 * - healthPromotion: the two Health Promotion reports, also open to programmatic users
 * - any: the Reports page itself, for anyone who can open at least one report
 */
export type ReportAccessRule = 'stock' | 'programmatic' | 'healthPromotion' | 'any';

export const HEALTH_PROMOTION_PRIVILEGE = 'App: reports.healthPromotion';

export interface ReportAccess {
  stock: boolean;
  programmatic: boolean;
  healthPromotion: boolean;
}

export function getReportAccess(user: LoggedInUser | undefined): ReportAccess {
  const isSuperUser = Boolean(
    user?.roles?.some(
      (role) => role.display === 'System Developer' || role.display === 'Application: Has Super User Privileges',
    ),
  );
  const hasPrivilege = (name: string) => Boolean(user?.privileges?.some((p) => p.display === name));
  const programmatic = isSuperUser || hasPrivilege('App: reports.programmatic');

  return {
    stock: isSuperUser || hasPrivilege('App: stockmanagement.dashboard') || hasPrivilege('App: reports.stockManagement'),
    programmatic,
    healthPromotion: programmatic || hasPrivilege(HEALTH_PROMOTION_PRIVILEGE),
  };
}

export function canOpenReport(rule: ReportAccessRule, access: ReportAccess): boolean {
  if (rule === 'any') {
    return access.stock || access.programmatic || access.healthPromotion;
  }
  return access[rule];
}
