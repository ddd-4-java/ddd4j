package io.ddd4j.sample.client.command;

import lombok.Getter;
import lombok.Setter;

import java.util.Set;

/**
 * 角色资料与权限编码修改。未提供的字段保持原值，空集合只清除编码权限。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public class UpdateRoleCmd {
    /**
     * 新角色名称，不改变角色编码。
     */
    private String displayName;
    /**
     * 角色的新说明，缺省时保留原说明。
     */
    private String description;
    /**
     * 角色关联的权限编码。省略时保留原值，空集合只解除按编码分配的权限。
     */
    private Set<String> permissionCodes;
}
