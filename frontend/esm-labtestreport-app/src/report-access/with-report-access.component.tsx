import React from 'react';
import { useTranslation } from 'react-i18next';
import { Tile } from '@carbon/react';
import { ConfigurableLink, useSession } from '@openmrs/esm-framework';
import { canOpenReport, getReportAccess, type ReportAccessRule } from './report-access';

/** Wraps a report page so that it renders only for users its access rule allows. */
export function withReportAccess<P extends object>(Page: React.ComponentType<P>, rule: ReportAccessRule) {
  function GuardedReportPage(props: P) {
    const session = useSession();

    if (!canOpenReport(rule, getReportAccess(session?.user))) {
      return <NoReportAccess />;
    }

    return <Page {...props} />;
  }

  GuardedReportPage.displayName = `withReportAccess(${Page.displayName ?? Page.name ?? 'Page'})`;
  return GuardedReportPage;
}

function NoReportAccess() {
  const { t } = useTranslation();

  return (
    <Tile style={{ margin: '2rem' }}>
      <h2 style={{ marginBottom: '1rem' }}>{t('noAccessTitle', "You don't have access to this page")}</h2>
      <p>{t('noReportAccessMessage', 'Your role is not allowed to view this report.')}</p>
      <ConfigurableLink to="${openmrsSpaBase}/home">{t('goToHome', 'Go to home page')}</ConfigurableLink>
    </Tile>
  );
}
