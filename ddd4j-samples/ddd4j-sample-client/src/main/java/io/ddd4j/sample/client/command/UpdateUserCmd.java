package io.ddd4j.sample.client.command;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Set;

/**
 * 用户资料与角色编码修改。未提供的字段保持原值，空集合只清除编码角色。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Setter
public class UpdateUserCmd {
    /**
     * 新登录名。缺省时保留原登录名。
     */
    private String username;
    /**
     * 新展示名称，独立于登录名和权限。
     */
    private String displayName;

    /**
     * 仅供请求写入的新口令，缺省或空白时保留现有口令。
     */
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String password;

    /**
     * 为真时停用，为假时启用，省略时不改变账号状态。
     */
    private Boolean disabled;
    /**
     * 按编码分配的角色。省略时保留原值，空集合清空编码关联，不影响按标识分配的角色。
     */
    private Set<String> roleCodes;
}
