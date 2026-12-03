import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { navigate, showSnackbar, userHasAccess, useSession } from '@openmrs/esm-framework';

/**
 * Pages from apps installed unchanged from npm, so they cannot check privileges themselves.
 * Each needs the same privilege that hides its link in config-core_demo.json; without it,
 * typing the page's URL would still open it.
 */
export const GUARDED_PAGES: Array<{ route: string; privilege: string }> = [
  { route: 'system-administration', privilege: 'App: systemAdministration.dashboard' },
  { route: 'cohort-builder', privilege: 'App: systemAdministration.cohortBuilder' },
  { route: 'form-builder', privilege: 'App: systemAdministration.formBuilder' },
  { route: 'forms', privilege: 'App: fastDataEntry.dashboard' },
];

export function findGuardedPage(pathname: string, spaBase: string) {
  return GUARDED_PAGES.find(
    ({ route }) => pathname === spaBase + route || pathname.startsWith(spaBase + route + '/'),
  );
}

/**
 * Rendered in the top navigation bar on every page. When the current page is one of
 * GUARDED_PAGES and the user lacks its privilege, sends them to the home page.
 */
export default function PageAccessGuard() {
  const { t } = useTranslation();
  const session = useSession();
  const [pathname, setPathname] = useState(window.location.pathname);

  useEffect(() => {
    const updatePathname = () => setPathname(window.location.pathname);
    window.addEventListener('single-spa:routing-event', updatePathname);
    return () => window.removeEventListener('single-spa:routing-event', updatePathname);
  }, []);

  useEffect(() => {
    const page = findGuardedPage(pathname, window.getOpenmrsSpaBase());
    if (page && session?.user && !userHasAccess(page.privilege, session.user)) {
      showSnackbar({
        kind: 'error',
        title: t('noAccessTitle', "You don't have access to this page"),
        subtitle: t('redirectedHomeMessage', 'You have been taken to the home page.'),
      });
      navigate({ to: '${openmrsSpaBase}/home' });
    }
  }, [pathname, session?.user, t]);

  return null;
}
