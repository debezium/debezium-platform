import { BrowserRouter as Router } from "react-router-dom";
import "@patternfly/react-core/dist/styles/base.css";
import "@patternfly/patternfly/patternfly-charts.css";
import '@patternfly/react-styles/css/utilities/Spacing/spacing.css';
import { OidcBoundary } from "./auth/OidcBoundary";
import { AppLayout } from "./appLayout/AppLayout";
import { AppRoutes } from "./AppRoutes";
import { AppContextProvider } from "./appLayout/AppContext";
import { NotificationProvider } from "./appLayout/AppNotificationContext";
import { GuidedTourProvider } from "./components/GuidedTourContext";
import { DocHelpProvider } from "./components/DocHelpContext";

function App() {
  return (
      <Router>
        <OidcBoundary>
          <AppContextProvider>
            <NotificationProvider>
              <GuidedTourProvider>
                <DocHelpProvider>
                  <AppLayout>
                    <AppRoutes />
                  </AppLayout>
                </DocHelpProvider>
              </GuidedTourProvider>
            </NotificationProvider>
          </AppContextProvider>
        </OidcBoundary>
      </Router>
  );
}

export default App;
