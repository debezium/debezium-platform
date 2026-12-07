import {
  PageSection,
  Button,
  EmptyState,
  EmptyStateActions,
  EmptyStateBody,
  EmptyStateFooter,
} from "@patternfly/react-core";
import React from "react";

const WelcomePage: React.FC = () => {
  return (
    <>
      <PageSection isFilled>
        <EmptyState titleText="Welcome to Stage" headingLevel="h4">
          <EmptyStateBody>
            The Stage UI provides visual tools to configure and manage data
            pipelines, including their sources, destinations, and
            transformations.
          </EmptyStateBody>
          <EmptyStateFooter>
            <EmptyStateActions>
              <Button variant="primary">Create a pipeline</Button>
            </EmptyStateActions>
            <EmptyStateActions>
              <Button variant="link">Source</Button>
              <Button variant="link">Destination</Button>
            </EmptyStateActions>
          </EmptyStateFooter>
        </EmptyState>
      </PageSection>
    </>
  );
};

export default WelcomePage;
