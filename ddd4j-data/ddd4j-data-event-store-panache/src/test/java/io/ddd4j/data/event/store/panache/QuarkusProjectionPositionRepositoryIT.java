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
package io.ddd4j.data.event.store.panache;

import io.ddd4j.data.event.store.panache.repository.impl.QuarkusProjectionPositionRepository;
import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.quarkus.arc.properties.IfBuildProperty;
import io.quarkus.test.junit.QuarkusTest;
import javax.inject.Inject;
import javax.persistence.EntityManager;
import javax.persistence.PersistenceContext;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link QuarkusProjectionPositionRepository} H2 集成测试（Task 7.3，本地必跑轨，Docker 无关）。
 *
 * <p>真实 Quarkus 容器（@QuarkusTest）＋真实 H2 内存库（{@code application.properties}，
 * MODE=PostgreSQL，devservices 关闭）＋真实 Panache 持久化原语，零 mock——完整验证
 * core SPI 语义↔Panache 持久化原语的组装：save/推进/读回循环、resetToZero 回退与
 * 缺行插入零位语义、upsert 与删除、跨投影流（handler 名）命名空间隔离。
 * 契约面与 {@code ProjectionPositionJpaIT}（-jpa 模块）对齐（incrementBy 为 -jpa 模块
 * 扩展，本模块无此方法，推进以 SPI 的 save + withNextEventNumber 表达）。
 *
 * <p>「重启读回」模拟：每次仓储调用即一个已提交事务（方法级 @Transactional）；
 * 读回前再 {@link EntityManager#clear()} 清空一级缓存，强制从库重载——等价于进程
 * 重启后新持久化上下文的可见性。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 1.0.x
 */
@DisplayName("QuarkusProjectionPositionRepository H2 IT")
@QuarkusTest
@IfBuildProperty(name = "ddd4j.quarkus.cqrs.projection.position-store", stringValue = "panache")
class QuarkusProjectionPositionRepositoryIT {

    /**
     * 投影流 ID＝handler 名（ProjectionHandler#getName 约定）。
     */
    private static final String ORDER_SUMMARY = "order-summary";

    /**
     * 供库存事件或状态恢复用例使用的快照样本。
     */
    private static final String INVENTORY_SNAPSHOT = "inventory-snapshot";

    /**
     * 测试使用或记录的多条投影位点。
     */
    @Inject
    QuarkusProjectionPositionRepository positions;

    /**
     * 为集成测试应用启动提供的框架配置。
     */
    @Inject
    ProjectionPanacheItCdiConfig itConfig;

    /**
     * 执行 JPA 查询和持久化操作的实体管理器。
     */
    @PersistenceContext
    EntityManager entityManager;

    /**
     * 测试执行前执行 <code>itConfig.clearPositions()</code> 完成资源准备。
     */
    @BeforeEach
    void cleanPositions() {
        itConfig.clearPositions();
    }

    /**
     * 验证<code>snapshot</code>为空，<code>positions.findAll()</code> 的大小为 <code>1</code>。
     */
    @Test
    void findAll_返回可修改的独立结果快照() {
        positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 7L));

        List<ProjectionPosition> snapshot = positions.findAll();
        snapshot.clear();

        assertThat(snapshot).isEmpty();
        assertThat(positions.findAll()).hasSize(1);
    }

    /**
     * 验证<code>position.getNextEventNumber()</code>为零，<code>position.getStreamId()</code> 等于 <code>ORDER_SUMMARY</code>，<code>position.getNextEventNumber()</code> 等于 <code>5L</code>。
     */
    @Test
    void saveAdvanceReload_完整循环_应跨持久化上下文读回最终位置() {
        // 先落零位行（dispatcher 冷启动路径）
        positions.save(DefaultProjectionPosition.zero(ORDER_SUMMARY));
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());

        // 逐事件推进到 5（dispatcher 实际用法：内存推进 + save 落库，SPI 的 save 即
        // upsert 原位更新；每步 save 各自事务提交后库中位置随之前进）
        ProjectionPosition current = DefaultProjectionPosition.zero(ORDER_SUMMARY);
        for (int i = 0; i < 5; i++) {
            current = current.withNextEventNumber(current.getNextEventNumber() + 1L);
            positions.save(current);
        }

        // 重启读回：清空一级缓存后从库重载，位置仍为 5（持久性，非托管态内存值）
        entityManager.clear();
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> {
                    assertThat(position.getStreamId()).isEqualTo(ORDER_SUMMARY);
                    assertThat(position.getNextEventNumber()).isEqualTo(5L);
                });
    }

    /**
     * 验证<code>position.getNextEventNumber()</code> 等于 <code>5L</code>，<code>position.getNextEventNumber()</code>为零。
     */
    @Test
    void resetToZero_推进后重置_应回退到0() {
        positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 5L));
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isEqualTo(5L));

        positions.resetToZero(ORDER_SUMMARY);

        entityManager.clear();
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());
    }

    /**
     * 验证<code>positions.findByStreamId(ORDER_SUMMARY)</code>为空，<code>position.getNextEventNumber()</code>为零。
     */
    @Test
    void resetToZero_流不存在_应插入零位行() {
        // 与 core InMemoryProjectionPositionRepository 同款语义：缺行 reset 后可读到 0
        assertThat(positions.findByStreamId(ORDER_SUMMARY)).isEmpty();

        positions.resetToZero(ORDER_SUMMARY);

        entityManager.clear();
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());
    }

    /**
     * 验证<code>positions.findByStreamId(ORDER_SUMMARY)</code>为空，<code>saved.getStreamId()</code> 等于 <code>ORDER_SUMMARY</code>，<code>positions.findAll()</code> 的大小为 <code>2</code>。
     */
    @Test
    void save不存在则插入存在则更新_delete后不可见_且命名空间隔离() {
        // save（缺行）→ 插入（dispatcher 首次推进路径依赖的 upsert 语义）
        assertThat(positions.findByStreamId(ORDER_SUMMARY)).isEmpty();
        ProjectionPosition saved = positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 7L));
        assertThat(saved.getStreamId()).isEqualTo(ORDER_SUMMARY);
        assertThat(saved.getNextEventNumber()).isEqualTo(7L);

        // save（已存在）→ 原位更新位置计数
        positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 9L));
        // 第二投影流独立落行（stream_id 自然主键隔离命名空间）
        positions.save(DefaultProjectionPosition.zero(INVENTORY_SNAPSHOT));

        entityManager.clear();
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isEqualTo(9L));
        assertThat(positions.findByStreamId(INVENTORY_SNAPSHOT))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());
        assertThat(positions.findAll()).hasSize(2);
        assertThat(positions.findAll())
                .extracting(ProjectionPosition::getStreamId)
                .containsExactlyInAnyOrder(ORDER_SUMMARY, INVENTORY_SNAPSHOT);

        // deleteByStreamId → 行删除、findAll 归空（另一流不受影响）
        positions.deleteByStreamId(ORDER_SUMMARY);
        entityManager.clear();
        assertThat(positions.findByStreamId(ORDER_SUMMARY)).isEmpty();
        assertThat(positions.findAll())
                .extracting(ProjectionPosition::getStreamId)
                .containsExactly(INVENTORY_SNAPSHOT);
    }
}
