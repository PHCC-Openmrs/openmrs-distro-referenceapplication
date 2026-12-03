import React from 'react';
import { useTranslation } from 'react-i18next';
import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { Tile } from '@carbon/react';
import { ConfigurableLink, useLeftNav, userHasAccess, useSession } from '@openmrs/esm-framework';
import { APP_STOCKMANAGEMENT_DASHBOARD } from './constants';
import Dashboard from './dashboard/home-dashboard.component';

const Root: React.FC = () => {
  const session = useSession();

  // The page is reachable by typing its URL, so it must check the same
  // privilege that decides whether its link is shown.
  if (!userHasAccess(APP_STOCKMANAGEMENT_DASHBOARD, session?.user)) {
    return <NoAccess />;
  }

  return <StockManagement />;
};

const StockManagement: React.FC = () => {
  const spaBasePath = `${window.spaBase}/stock-management`;

  useLeftNav({
    name: 'stock-page-dashboard-slot',
    basePath: spaBasePath,
  });

  return (
    <main className="omrs-main-content">
      <BrowserRouter basename={window.spaBase}>
        <Routes>
          <Route path="/stock-management" element={<Dashboard />} />
          <Route path="/stock-management/:dashboard/*" element={<Dashboard />} />
        </Routes>
      </BrowserRouter>
    </main>
  );
};

const NoAccess: React.FC = () => {
  const { t } = useTranslation();

  return (
    <main className="omrs-main-content">
      <Tile style={{ margin: '2rem' }}>
        <h2 style={{ marginBottom: '1rem' }}>{t('noAccessTitle', "You don't have access to this page")}</h2>
        <p>{t('noAccessStockMessage', 'Your role is not allowed to use stock management.')}</p>
        <ConfigurableLink to="${openmrsSpaBase}/home">{t('goToHome', 'Go to home page')}</ConfigurableLink>
      </Tile>
    </main>
  );
};

export default Root;
