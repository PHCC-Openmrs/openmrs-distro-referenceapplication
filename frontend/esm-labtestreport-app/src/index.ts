/**
 * Entry point of this microfrontend. Registers a "Reports" landing page plus the three
 * interactive report pages (Lab Test Summary, Patient Encounter Summary, Disease Surveillance
 * Summary), and a card link for each on the System Administration page.
 */
import { getAsyncLifecycle } from '@openmrs/esm-framework';
import { moduleName } from './constants';
import type { ComponentType } from 'react';
import type { ReportAccessRule } from './report-access/report-access';
import { registerFormExpressionHelpers } from './form-expression-helpers';

const options = {
  featureName: 'labtestreport',
  moduleName,
};

export const importTranslation = (require as any).context('../translations', false, /.json$/, 'lazy');

/**
 * Registers a report page that renders only for users its access rule allows. Report pages can
 * be opened by typing their URL, so hiding their tiles on the Reports page is not enough.
 */
function reportPage(load: () => Promise<{ default: ComponentType }>, rule: ReportAccessRule) {
  return getAsyncLifecycle(
    () =>
      Promise.all([load(), import('./report-access/with-report-access.component')]).then(
        ([page, { withReportAccess }]) => ({ default: withReportAccess(page.default, rule) }),
      ),
    options,
  );
}

export function startupApp() {
  registerFormExpressionHelpers();
}

export const reportsHome = reportPage(() => import('./reports-home/reports-home.component'), 'any');

export const labTestSummaryReport = reportPage(() => import('./lab-test-summary/lab-test-summary.component'), 'programmatic');

export const patientEncounterSummaryReport = reportPage(() => import('./patient-encounter-summary/patient-encounter-summary.component'), 'programmatic');

export const diseaseSummaryReport = reportPage(() => import('./disease-summary/disease-summary.component'), 'programmatic');

export const ewarsReport = reportPage(() => import('./ewars-report/ewars-report.component'), 'programmatic');

export const rhActivityReport = reportPage(() => import('./rh-activity-report/rh-activity-report.component'), 'programmatic');

export const stockReportsHome = reportPage(() => import('./stock-reports-home/stock-reports-home.component'), 'stock');

export const stockLedgerReport = reportPage(() => import('./stock-ledger/stock-ledger.component'), 'stock');

export const stockConsumptionReport = reportPage(() => import('./stock-consumption/stock-consumption.component'), 'stock');

export const stockDistributionReport = reportPage(() => import('./stock-distribution/stock-distribution.component'), 'stock');

export const stockWastageReport = reportPage(() => import('./stock-wastage/stock-wastage.component'), 'stock');

export const stockAdjustmentsReport = reportPage(() => import('./stock-adjustments/stock-adjustments.component'), 'stock');

export const stockExpiryRiskReport = reportPage(() => import('./stock-expiry-risk/stock-expiry-risk.component'), 'stock');

export const stockBatchBalanceReport = reportPage(() => import('./stock-batch-balance/stock-batch-balance.component'), 'stock');

export const stockBatchHistoryReport = reportPage(() => import('./stock-batch-history/stock-batch-history.component'), 'stock');

export const stockDaysRemainingReport = reportPage(() => import('./stock-days-remaining/stock-days-remaining.component'), 'stock');

export const stockReorderReport = reportPage(() => import('./stock-reorder/stock-reorder.component'), 'stock');

export const stockStockoutFrequencyReport = reportPage(() => import('./stock-stockout-frequency/stock-stockout-frequency.component'), 'stock');

export const cmamSummaryReport = reportPage(() => import('./cmam-summary/cmam-summary.component'), 'programmatic');

export const cmamAbove5SummaryReport = reportPage(() => import('./cmam-summary/cmam-above5-summary.component'), 'programmatic');

export const childUnder5Report = reportPage(() => import('./nutrition-report/child-under-5-report.component'), 'programmatic');

export const childAbove5Report = reportPage(() => import('./nutrition-report/child-above-5-report.component'), 'programmatic');

export const referralFormReport = reportPage(() => import('./referral-form-report/referral-form-report.component'), 'programmatic');

export const ncdPatientCardReport = reportPage(() => import('./ncd-patient-card-report/ncd-patient-card-report.component'), 'programmatic');

export const nursingReport = reportPage(() => import('./nursing-report/nursing-report.component'), 'programmatic');

export const healthPromotionReport = reportPage(() => import('./health-promotion-report/health-promotion-report.component'), 'healthPromotion');

export const monthlyHealthPromotionReport = reportPage(() => import('./monthly-health-promotion-report/monthly-health-promotion-report.component'), 'healthPromotion');

export const srhReport = reportPage(() => import('./srh-report/srh-report.component'), 'programmatic');

export const medicineDistributionReport = reportPage(() => import('./medicine-distribution-report/medicine-distribution-report.component'), 'stock');

export const labTestSummaryLink = getAsyncLifecycle(() => import('./lab-test-summary-link.component'), options);

export const patientEncounterSummaryLink = getAsyncLifecycle(
  () => import('./patient-encounter-summary-link.component'),
  options,
);

export const diseaseSummaryLink = getAsyncLifecycle(() => import('./disease-summary-link.component'), options);

export const stockLedgerLink = getAsyncLifecycle(() => import('./stock-ledger-link.component'), options);

export const cmamSummaryLink = getAsyncLifecycle(() => import('./cmam-summary-link.component'), options);

export const reportsOverviewLink = getAsyncLifecycle(() => import('./reports-overview-link.component'), options);

export const pageAccessGuard = getAsyncLifecycle(
  () => import('./report-access/page-access-guard.extension'),
  options,
);

export const notificationsButton = getAsyncLifecycle(
  () => import('./notifications/notifications-button.component'),
  options,
);

export const notificationsPanel = getAsyncLifecycle(
  () => import('./notifications/notifications-panel.component'),
  options,
);
