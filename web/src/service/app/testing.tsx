import { render, screen, within } from '@testing-library/react';
import userEvent, { type UserEvent } from '@testing-library/user-event';
import type { ServiceApi } from '../data/api';
import { createServiceMock, type Scenario, type ServiceMock } from '../data/mock';
import { ServiceApp } from './ServiceApp';

export function openAt(
  path: string,
  scenario: Scenario = 'owner',
  options: { serverGaps?: boolean } = {},
): { api: ServiceMock; user: UserEvent } {
  const api = createServiceMock({ scenario, delayMs: 0, serverGaps: options.serverGaps });
  return { api, user: openWith(path, api) };
}

export function openWith(path: string, api: ServiceApi): UserEvent {
  window.scrollTo = () => {};
  window.history.replaceState(null, '', path);
  const user = userEvent.setup();
  render(<ServiceApp api={api} />);
  return user;
}

export function sideMenuLink(name: string): HTMLElement {
  return within(screen.getByRole('navigation', { name: '프로젝트 메뉴' })).getByRole('link', { name: new RegExp(`^${name}`) });
}
