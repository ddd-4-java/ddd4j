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
package io.ddd4j.spring.projection;

import io.ddd4j.core.cqrs.readmodel.ProjectionCommitResult;
import io.ddd4j.core.cqrs.readmodel.ProjectionCommitter;
import io.ddd4j.core.cqrs.readmodel.ProjectionWork;
import io.ddd4j.data.event.store.jpa.JpaProjectionCommitter;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

/**
 * 使用真实 Spring 事务执行投影条件提交，避免依赖 @Transactional 自调用。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SpringProjectionCommitter implements ProjectionCommitter {

    /**
     * 为消息或投影事务提供实体管理器的工厂。
     */
    private final EntityManagerFactory entityManagerFactory;
    /**
     * 由 Spring 管理事务边界的执行模板。
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * 使用 Spring 事务管理器创建条件提交器。
     *
     * @param entityManagerFactory JPA 实体管理器工厂
     * @param transactionManager   Spring 事务管理器
     */
    public SpringProjectionCommitter(EntityManagerFactory entityManagerFactory,
                                     PlatformTransactionManager transactionManager) {
        this.entityManagerFactory = Objects.requireNonNull(entityManagerFactory, "entityManagerFactory must not be null");
        this.transactionTemplate = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
    }

    /**
     * 在一个 Spring 事务内执行条件提交，任何异常都由事务管理器回滚。
     *
     * @param streamId         投影流标识
     * @param expectedPosition 本批次开始时的期望位置
     * @param nextPosition     下次从事件存储读取的起点
     * @param viewWork         与检查点处于同一事务的视图写入操作
     * @return 本批次成功提交或因位置变化而跳过的结果
     */
    @Override
    public ProjectionCommitResult commit(String streamId, long expectedPosition, long nextPosition,
                                         ProjectionWork viewWork) {
        return transactionTemplate.execute(status -> new JpaProjectionCommitter(
                SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory))
                .commit(streamId, expectedPosition, nextPosition, viewWork));
    }
}
