import { StrictMode } from 'react';
import { createRoot, hydrateRoot } from 'react-dom/client';
import { createHttpServiceApi } from '../data/http';
import { ServiceApp } from './ServiceApp';
import '../../common/app.css';
import '../styles/tokens.css';
import '../styles/base.css';
import '../styles/parts.css';
import '../styles/layout.css';
import '../login/landing.css';
import '../login/auth.css';
import '../projects/projects.css';
import '../home/home.css';
import '../review/review.css';
import '../knowledge/knowledge.css';
import '../activity/activity.css';
import '../settings/skills.css';
import '../connect/connect.css';
import '../team/team.css';
import '../settings/settings.css';
import '../task/tasks.css';

const container = document.getElementById('root')!;

if (import.meta.env.VITE_API === 'mock') {
  void import('./mockMain').then(({ startMock }) => startMock(createRoot(container)));
} else {
  const app = (
    <StrictMode>
      <ServiceApp api={createHttpServiceApi()} />
    </StrictMode>
  );
  if (container.hasChildNodes()) hydrateRoot(container, app);
  else createRoot(container).render(app);
}
