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
 * 投影条件提交结果，区分已提交与被其他实例推进后的跳过。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public enum ProjectionCommitResult {
    /**
     * 视图与检查点已在当前事务中完成。
     */
    COMMITTED,
    /**
     * 检查点已被其他实例推进，本次旧位置工作不应重复执行。
     */
    SUPERSEDED,
    /**
     * 当前实现无法完成提交；实现也可直接抛出异常强制回滚。
     */
    FAILED
}
