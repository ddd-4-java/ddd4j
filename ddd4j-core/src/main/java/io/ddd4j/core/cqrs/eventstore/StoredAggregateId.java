package io.ddd4j.core.cqrs.eventstore;

import com.fasterxml.jackson.annotation.JsonValue;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;

import java.util.Objects;

/**
 * 关系型同步适配器读回的聚合标识。保留原类型前缀，允许标识值本身包含冒号。
 * 响应式适配器使用相同的列格式，并借助 EntityIdRegistry 恢复注册的业务类型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class StoredAggregateId implements AggregateRootId {

    /**
     * Java 序列化兼容标识。
     */
    private static final long serialVersionUID = 1L;
    /**
     * 保留业务标识中的冒号及前导零。
     */
    private final String typedId;
    /**
     * 首个冒号分开类型前缀与原始标识。
     */
    private final int separator;

    /**
     * 将事件表保存的标识还原为包含类型信息的聚合键。
     *
     * @param typedId 事件表保存的类型化聚合标识
     */
    public StoredAggregateId(String typedId) {
        this.typedId = Objects.requireNonNull(typedId, "typedId");
        this.separator = typedId.indexOf(':');
        if (separator <= 0) {
            throw new IllegalArgumentException("Invalid typed aggregate id: " + typedId);
        }
    }

    /**
     * 读取标识所属的实体类型。
     *
     * @return 用于区分不同实体的类型
     */
    @Override
    public EntityType getType() {
        return new StringEntityType(typedId.substring(0, separator));
    }

    /**
     * 读取不含类型前缀的实体键。
     *
     * @return 标识的业务值
     */
    @Override
    @JsonValue
    public String asString() {
        return typedId.substring(separator + 1);
    }

    /**
     * 将实体类型和业务键组合为可持久化的标识。
     *
     * @return 带类型前缀的完整标识
     */
    @Override
    public String asTypedString() {
        return typedId;
    }

    /**
     * 比较两个标识的值。
     *
     * @param other 用于比较的对象
     * @return 标识值相同时为 {@code true}
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof StoredAggregateId && typedId.equals(((StoredAggregateId) other).typedId);
    }

    /**
     * 根据标识值计算哈希码。
     *
     * @return 与标识相等规则一致的哈希值
     */
    @Override
    public int hashCode() {
        return typedId.hashCode();
    }

    /**
     * 输出便于诊断的标识文本。
     *
     * @return 当前标识的文本表示
     */
    @Override
    public String toString() {
        return typedId;
    }
}
