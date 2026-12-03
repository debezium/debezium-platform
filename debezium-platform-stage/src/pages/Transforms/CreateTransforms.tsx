import * as React from "react";
import {
  ActionList,
  ActionListGroup,
  ActionListItem,
  Button,
  ButtonType,
  PageSection,
  Skeleton,
} from "@patternfly/react-core";
import { useRef, useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import { fetchData, mutationErrorMessage, TransformData, TransformPayload, useCreateResource } from "src/apis";

import { useNotification } from "@appContext/AppNotificationContext";
import { useTranslation } from "react-i18next";
import { useQuery } from "@tanstack/react-query";
import { PageHeader } from "@patternfly/react-component-groups";
import CreateTransformForm, {
  CreateTransformFormHandle,
} from "@components/CreateTransformForm";
import { transformsPath } from "../../apis/endpoints";
import { PermissionButton } from "../../auth/PermissionButton";

export interface ICreateTransformsProps {
  modelLoaded?: boolean;
  onSelection?: (selection: TransformData[]) => void;
  sourceType?: string;
  initialTransform?: TransformData;
}

const CreateTransforms: React.FunctionComponent<ICreateTransformsProps> = ({
  modelLoaded,
  onSelection,
  sourceType,
  initialTransform,
}) => {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { t } = useTranslation();
  const { addNotification } = useNotification();
  const createTransform = useCreateResource<TransformData>();
  const formRef = useRef<CreateTransformFormHandle>(null);
  const [isLoading, setIsLoading] = useState(false);

  const fromId = modelLoaded ? null : searchParams.get("from");

  const { data: existingTransforms = [], isLoading: isTransformsLoading } = useQuery<TransformData[]>({
    queryKey: ["transforms"],
    queryFn: () => fetchData<TransformData[]>(transformsPath())
  });

  const existingNames = React.useMemo(() => {
    return Array.isArray(existingTransforms)
      ? existingTransforms.map((tr) => tr.name)
      : [];
  }, [existingTransforms]);

  const seedTransform = React.useMemo(() => {
    if (initialTransform) return initialTransform;
    if (!fromId) return undefined;
    return existingTransforms.find((tr) => String(tr.id) === fromId);
  }, [initialTransform, fromId, existingTransforms]);

  const isCopy = !!seedTransform;

  const createNewTransform = async (payload: TransformPayload) => {
    setIsLoading(true);
    try {
      const created = await createTransform.mutateAsync({
        url: transformsPath(),
        payload,
        resource: "transforms",
      });
      modelLoaded && onSelection?.([created as TransformData]);
      addNotification(
        "success",
        `Create successful`,
        `Transform "${payload.name}" created successfully.`
      );
      if (!modelLoaded) {
        if (isCopy && created?.id) {
          navigate(`/transform/${created.id}?state=view`);
        } else {
          navigate("/transform");
        }
      }
    } catch (error) {
      addNotification(
        "danger",
        `Transform creation failed`,
        `Failed to create ${payload.name}: ${mutationErrorMessage(error)}`
      );
    } finally {
      setIsLoading(false);
    }
  };

  return (
    <>
      {!modelLoaded && (
        <PageHeader
          title={t("transform:create.title")}
          subtitle={t("transform:create.description")}
        />
      )}

      <PageSection
        isFilled
        padding={modelLoaded ? { default: "noPadding" } : undefined}
      >
        {!!fromId && isTransformsLoading ? (
          <>
            <Skeleton fontSize="md" width="40%" />
            <br />
            <Skeleton fontSize="md" width="70%" />
          </>
        ) : (
          <CreateTransformForm
            key={seedTransform ? `copy-${seedTransform.id}` : "create"}
            ref={formRef}
            onSubmit={createNewTransform}
            existingNames={existingNames}
            sourceType={sourceType}
            initialTransform={seedTransform}
            isCopy={isCopy}
            {...(modelLoaded ? { defaultLayoutMode: "tabs" as const } : {})}
          />
        )}
      </PageSection>

      <PageSection
        className="pf-m-sticky-bottom"
        isFilled={false}
        padding={modelLoaded ? { default: "noPadding" } : undefined}
      >
        <ActionList>
          <ActionListGroup>
            <ActionListItem>
              <PermissionButton
                permission="transform:write"
                variant="primary"
                isLoading={isLoading}
                isDisabled={isLoading || (!!fromId && isTransformsLoading)}
                type={ButtonType.submit}
                onClick={(e) => {
                  e.preventDefault();
                  formRef.current?.submit();
                }}
              >
                {t("transform:create.title")}
              </PermissionButton>
            </ActionListItem>
            <ActionListItem>
              {!modelLoaded && (
                <Button variant="link" onClick={() => navigate("/transform")}>
                  {t("back")}
                </Button>
              )}
            </ActionListItem>
          </ActionListGroup>
        </ActionList>
      </PageSection>
    </>
  );
};

export { CreateTransforms };
