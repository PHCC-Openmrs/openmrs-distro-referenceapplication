import React from 'react';
import { vi, describe, it, expect, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import { type Session, useLeftNav, userHasAccess, useSession } from '@openmrs/esm-framework';
import Root from './root.component';

const mockUseSession = vi.mocked(useSession);
const mockUserHasAccess = vi.mocked(userHasAccess);
const mockUseLeftNav = vi.mocked(useLeftNav);

vi.mock('./dashboard/home-dashboard.component', () => ({
  default: () => <div>Stock dashboard</div>,
}));

function loginWithPrivileges(...privileges: Array<string>) {
  mockUseSession.mockReturnValue({
    authenticated: true,
    sessionId: 'session-id',
    user: { privileges: privileges.map((display) => ({ display })), roles: [] },
  } as unknown as Session);
}

describe('Stock management page opened by URL', () => {
  beforeEach(() => {
    window.spaBase = '/openmrs/spa';
    window.getOpenmrsSpaBase = () => '/openmrs/spa/';
    window.history.pushState({}, '', '/openmrs/spa/stock-management');
    mockUserHasAccess.mockImplementation((privilege, user) =>
      user.privileges.some((p) => p.display === privilege),
    );
  });

  it('shows stock management to a user with the stock dashboard privilege', () => {
    loginWithPrivileges('App: stockmanagement.dashboard');
    render(<Root />);

    expect(screen.getByText('Stock dashboard')).toBeInTheDocument();
    expect(mockUseLeftNav).toHaveBeenCalled();
  });

  it('blocks stock management, including its side menu, for a user without the privilege', () => {
    loginWithPrivileges('Add Patients');
    render(<Root />);

    expect(screen.queryByText('Stock dashboard')).not.toBeInTheDocument();
    expect(screen.getByText("You don't have access to this page")).toBeInTheDocument();
    expect(mockUseLeftNav).not.toHaveBeenCalled();
  });
});
