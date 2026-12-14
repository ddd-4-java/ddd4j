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
package io.ddd4j.core.cqrs.readmodel;

/**
 * 投影条件提交期间发现检查点被其他实例推进，要求整个事务回滚的并发异常。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class ProjectionConcurrentModificationException extends IllegalStateException {

    /**
     * Java 序列化兼容标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 记录发生竞争的投影流与旧位置。
     *
     * @param streamId         投影流标识
     * @param expectedPosition 调用方持有的旧位置
     */
    public ProjectionConcurrentModificationException(String streamId, long expectedPosition) {
        super("Projection position advanced concurrently for stream " + streamId
                + "; expected position " + expectedPosition);
    }
}
