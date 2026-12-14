package io.ddd4j.core.cqrs.eventstore;

import com.fasterxml.jackson.annotation.JsonValue;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;

import java.util.Objects;

/**
 * 关系型同步适配器读回的聚合标识。保留原类型前缀，允许标识值本身包含冒号。
 * 响应式适配器使用相同的列格式，并借助 EntityIdRegistry 恢复注册的业务类型。
 */
public final class StoredAggregateId implements AggregateRootId {

    private static final long serialVersionUID = 1L;
    /** 保留业务标识中的冒号及前导零。 */
    private final String typedId;
    /** 首个冒号分开类型前缀与原始标识。 */
    private final int separator;

    /** @param typedId 事件表保存的类型化聚合标识 */
    public StoredAggregateId(String typedId) {
        this.typedId = Objects.requireNonNull(typedId, "typedId");
        this.separator = typedId.indexOf(':');
        if (separator <= 0) {
            throw new IllegalArgumentException("Invalid typed aggregate id: " + typedId);
        }
    }

    @Override
    public EntityType getType() {
        return new StringEntityType(typedId.substring(0, separator));
    }

    @Override
    @JsonValue
    public String asString() {
        return typedId.substring(separator + 1);
    }

    @Override
    public String asTypedString() {
        return typedId;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof StoredAggregateId && typedId.equals(((StoredAggregateId) other).typedId);
    }

    @Override
    public int hashCode() {
        return typedId.hashCode();
    }

    @Override
    public String toString() {
        return typedId;
    }
}
