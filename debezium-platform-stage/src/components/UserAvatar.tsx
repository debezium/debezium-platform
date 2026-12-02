import {
  Dropdown,
  MenuToggleElement,
  MenuToggle,
  Avatar,
  DropdownList,
  DropdownItem,
  Divider,
} from "@patternfly/react-core";
import React, { useState } from "react";
import { useTranslation } from "react-i18next";
import imgAvatar from "@patternfly/react-core/src/components/assets/avatarImg.svg";

type UserAvatarProps = {
  displayName: string;
  email?: string;
  roles: string[];
  onSignOut: () => void;
};

const UserAvatar: React.FC<UserAvatarProps> = ({
  displayName,
  email,
  roles,
  onSignOut,
}) => {
  const { t } = useTranslation();
  const [isDropdownOpen, setIsDropdownOpen] = useState(false);
  const name = displayName || email || t("auth.signedIn");

  return (
    <Dropdown
      isOpen={isDropdownOpen}
      onSelect={() => setIsDropdownOpen(false)}
      onOpenChange={(isOpen: boolean) => setIsDropdownOpen(isOpen)}
      popperProps={{ position: "right" }}
      toggle={(toggleRef: React.Ref<MenuToggleElement>) => (
        <MenuToggle
          ref={toggleRef}
          onClick={() => setIsDropdownOpen((open) => !open)}
          isFullHeight
          isExpanded={isDropdownOpen}
          icon={<Avatar src={imgAvatar} alt="" />}
        >
          {name}
        </MenuToggle>
      )}
    >
      <DropdownList>
        <DropdownItem key="identity" isDisabled description={email}>
          {name}
        </DropdownItem>
        <DropdownItem key="roles" isDisabled>
          {t("auth.roles")}: {roles.length > 0 ? roles.join(", ") : t("auth.noRoles")}
        </DropdownItem>
        <Divider component="li" key="separator" />
        <DropdownItem key="sign-out" onClick={onSignOut}>
          {t("auth.signOut")}
        </DropdownItem>
      </DropdownList>
    </Dropdown>
  );
};

export default UserAvatar;
