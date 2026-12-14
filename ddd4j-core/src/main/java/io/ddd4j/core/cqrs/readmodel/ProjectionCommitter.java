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
 * 将读模型更新与检查点推进收敛为一个条件提交端口，由具体存储/事务适配器实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ProjectionCommitter {

    /**
     * 在旧位置仍然有效时执行视图工作并推进检查点。
     *
     * <p>实现必须保证：旧位置已变化时不执行 viewWork；viewWork 或检查点更新失败时，
     * 已执行的视图副作用与检查点必须整体回滚。viewWork 执行期间发现并发推进时，
     * 应抛出 {@link ProjectionConcurrentModificationException} 强制回滚，而不是提交部分结果。</p>
     *
     * @param streamId         投影流标识
     * @param expectedPosition 读取事件块之前的位置
     * @param nextPosition     源事件块给出的下一待处理位置
     * @param viewWork         与检查点同事务的视图更新
     * @return 已提交或旧位置已被替代的结果
     */
    ProjectionCommitResult commit(String streamId, long expectedPosition, long nextPosition, ProjectionWork viewWork);
}
