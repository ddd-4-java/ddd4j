/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.data.mq.store.jpa;

import java.io.Serializable;
import java.util.Objects;

/**
 * Inbox 的复合数据库主键：同一消费者内消息唯一，不同消费者互不影响。
 */
public class InboxRecordEntityId implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 稳定消费者标识。 */
    private String consumerId;
    /** 稳定消息标识。 */
    private String messageId;

    /**
     * JPA 所需无参构造器。
     */
    public InboxRecordEntityId() {
    }

    /**
     * 创建复合主键。
     *
     * @param consumerId 稳定消费者标识
     * @param messageId  稳定消息标识
     */
    public InboxRecordEntityId(String consumerId, String messageId) {
        this.consumerId = consumerId;
        this.messageId = messageId;
    }

    /**
     * @return 稳定消费者标识
     */
    public String getConsumerId() {
        return consumerId;
    }

    /**
     * @param consumerId 稳定消费者标识
     */
    public void setConsumerId(String consumerId) {
        this.consumerId = consumerId;
    }

    /**
     * @return 稳定消息标识
     */
    public String getMessageId() {
        return messageId;
    }

    /**
     * @param messageId 稳定消息标识
     */
    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (Objects.isNull(other) || getClass() != other.getClass()) {
            return false;
        }
        InboxRecordEntityId that = (InboxRecordEntityId) other;
        return Objects.equals(consumerId, that.consumerId) && Objects.equals(messageId, that.messageId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(consumerId, messageId);
    }
}
