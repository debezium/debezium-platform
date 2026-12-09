import {
  Dropdown,
  MenuToggleElement,
  MenuToggle,
  Avatar,
  DropdownList,
  DropdownItem,
  Divider,
  Label,
} from "@patternfly/react-core";
import React, { useState } from "react";
import { useTranslation } from "react-i18next";
import imgAvatar from "@patternfly/react-core/src/components/assets/avatarImg.svg";
import "./UserAvatar.css";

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
      className="user-avatar-menu"
      isOpen={isDropdownOpen}
      onSelect={() => setIsDropdownOpen(false)}
      onOpenChange={(isOpen: boolean) => setIsDropdownOpen(isOpen)}
      maxMenuHeight="min(24rem, 70vh)"
      popperProps={{
        position: "right",
        width: "min(16rem, calc(100vw - 1.5rem))",
        preventOverflow: true,
      }}
      toggle={(toggleRef: React.Ref<MenuToggleElement>) => (
        <MenuToggle
          ref={toggleRef}
          onClick={() => setIsDropdownOpen((open) => !open)}
          isExpanded={isDropdownOpen}
          icon={<Avatar src={imgAvatar} alt="" size="sm" />}
        >
          {name}
        </MenuToggle>
      )}
    >
      <DropdownList>
        <DropdownItem
          key="identity"
          className="user-avatar-info"
          isDisabled
          description={email}
        >
          {name}
        </DropdownItem>
        <DropdownItem key="roles" isDisabled className="user-avatar-roles-item user-avatar-info">
          <span className="user-avatar-roles__label">{t("auth.roles")}</span>
          {roles.length > 0 ? (
            <span className="user-avatar-roles">
              {roles.map((role, index) => (
                <Label key={`${role}-${index}`} color="grey" variant="outline" isCompact>
                  {role}
                </Label>
              ))}
            </span>
          ) : (
            t("auth.noRoles")
          )}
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
