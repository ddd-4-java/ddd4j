package @@package@@.domain.model;

import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.kit.lang.StrKit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.Objects;

/**
 * 租户内的业务配置。父编码只在请求关联信息时读取，不参与修改决策。
 *
 * @author PartMe.AI
 */
@Getter
@Setter
public class Config extends AggregateRoot<Long> {
    private Long id;
    private String configCode;
    @Setter(AccessLevel.PACKAGE)
    private String configValue;
    private Long parentId;
    private String parentCode;

    @Override
    public Long id() {
        return id;
    }

    /**
     * 接受有效的新值，重复提交相同内容时保持原状态。
     *
     * @param value 新值
     * @return 配置是否发生变化
     * @throws IllegalArgumentException 值为空或只有空白字符
     */
    public boolean changeValue(String value) {
        if (StrKit.isBlank(value)) {
            throw new IllegalArgumentException("配置值不能为空");
        }
        if (Objects.equals(configValue, value)) {
            return false;
        }
        configValue = value;
        return true;
    }
}
