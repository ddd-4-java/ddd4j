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
package io.ddd4j.data.event.store.mybatis;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.data.event.store.mybatis.repository.impl.MybatisProjectionPositionRepository;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link MybatisProjectionPositionRepository} 纯 MyBatis＋H2 全量契约集成测试（Task 7.4，
 * 本地必跑轨）。
 *
 * <p>零容器：{@code TestDatabase.create(JdbcDataSource)} 直连 H2 内存库，DDL 在 {@code @BeforeAll}
 * 手工执行（表结构与 -jpa/-panache 模块 {@code ProjectionPositionEntity} 同构——
 * {@code stream_id} 自然主键＋{@code next_event_number} 计数列，DDL parity），零 mock
 * ——完整验证 core SPI 语义↔手写 SQL（含 H2 MERGE INTO 原子 upsert）的组装：
 * save→自增→重读往返、resetToZero 回退（含缺行插入零位行）、跨投影流（handler 名）
 * 命名空间隔离、upsert 与删除语义。
 *
 * <p>「重启读回」模拟：仓储无任何缓存（每方法独立 SqlSession 直达库），断言前新建仓储
 * 实例重读——等价于进程重启后新实例的可见性。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DisplayName("MybatisProjectionPositionRepository 纯 MyBatis + H2 全量契约 IT")
class ProjectionPositionMybatisIT {

    /**
     * 投影流 ID＝handler 名（ProjectionHandler#getName 约定）。
     */
    private static final String ORDER_SUMMARY = "order-summary";

    /**
     * 作为库存投影测试输入或比较基准的快照数据。
     */
    private static final String INVENTORY_SNAPSHOT = "inventory-snapshot";

    /**
     * 与 -jpa/-panache 模块同构的 DDL（列集 parity：{@code stream_id} VARCHAR(250)
     * 自然主键＋{@code next_event_number} BIGINT 非空计数）。
     */
    private static final String DDL =
            "create table if not exists ddd4j_projection_position (" +
                    "  stream_id varchar(250) not null primary key," +
                    "  next_event_number bigint not null" +
                    ")";

    /**
     * 负责获取 JDBC 连接并执行 SQL 操作的访问入口。
     */
    private static TestDatabase database;

    /**
     * 测试使用或记录的多条投影位点。
     */
    private MybatisProjectionPositionRepository positions;

    /**
     * 测试前依次初始化<code>database</code>。
     */
    @BeforeAll
    static void setUpDatabase() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:ddd4j_projection_database_it;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        database = TestDatabase.create(dataSource);
        database.execute(DDL);
    }

    /**
     * 测试前依次初始化<code>positions</code>。
     */
    @BeforeEach
    void cleanPositions() {
        database.execute("delete from ddd4j_projection_position");
        // 每用例新建仓储实例：受测代码零状态，亦证明断言不依赖任何实例内缓存
        positions = new MybatisProjectionPositionRepository(database);
    }

    /**
     * 验证<code>saved.getStreamId()</code> 等于 <code>ORDER_SUMMARY</code>，<code>saved.getNextEventNumber()</code>为零，<code>position.getNextEventNumber()</code> 等于 <code>5L</code>。
     */
    @Test
    void saveIncrReload_完整循环_应跨仓储实例读回最终位置() {
        // 先落零位行（dispatcher 冷启动路径）
        ProjectionPosition saved = positions.save(DefaultProjectionPosition.zero(ORDER_SUMMARY));
        assertThat(saved.getStreamId()).isEqualTo(ORDER_SUMMARY);
        assertThat(saved.getNextEventNumber()).isZero();
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());

        // 逐事件推进到 5（每次一条 MERGE INTO 原子 upsert）
        ProjectionPosition current = saved;
        for (long i = 0; i < 5; i++) {
            current = positions.save(current.withNextEventNumber(current.getNextEventNumber() + 1));
        }
        assertThat(current.getNextEventNumber()).isEqualTo(5L);

        // 重启读回：新建仓储实例从库重读，位置仍为 5（持久性，非实例态内存值）
        assertThat(new MybatisProjectionPositionRepository(database).findByStreamId(ORDER_SUMMARY))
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

        assertThat(new MybatisProjectionPositionRepository(database).findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());
    }

    /**
     * 验证<code>position.getNextEventNumber()</code>为零。
     */
    @Test
    void resetToZero_流不存在_应插入零位行() {
        // 与 core InMemoryProjectionPositionRepository 同款语义：缺行 reset 后可读到 0
        positions.resetToZero(ORDER_SUMMARY);

        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());
    }

    /**
     * 验证<code>position.getNextEventNumber()</code> 等于 <code>3L</code>，<code>position.getNextEventNumber()</code>为零，<code>positions.findAll()</code> 的大小为 <code>2</code>。
     */
    @Test
    void 两个handler命名空间_分别save后独立推进_互不串扰() {
        positions.save(DefaultProjectionPosition.zero(ORDER_SUMMARY));
        positions.save(DefaultProjectionPosition.zero(INVENTORY_SNAPSHOT));

        // 仅推进 order-summary：inventory-snapshot 不受影响（stream_id 自然主键隔离）
        positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 3L));

        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isEqualTo(3L));
        assertThat(positions.findByStreamId(INVENTORY_SNAPSHOT))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isZero());
        assertThat(positions.findAll()).hasSize(2);
        assertThat(positions.findAll())
                .extracting(ProjectionPosition::getStreamId)
                .containsExactlyInAnyOrder(ORDER_SUMMARY, INVENTORY_SNAPSHOT);
    }

    /**
     * 验证<code>positions.findByStreamId(ORDER_SUMMARY)</code>为空，<code>saved.getStreamId()</code> 等于 <code>ORDER_SUMMARY</code>，<code>positions.findAll()</code>为空。
     */
    @Test
    void save不存在则插入存在则更新_delete后不可见() {
        // save（缺行）→ MERGE INTO 插入（dispatcher 首次推进路径依赖的 upsert 语义）
        assertThat(positions.findByStreamId(ORDER_SUMMARY)).isEmpty();
        ProjectionPosition saved = positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 7L));
        assertThat(saved.getStreamId()).isEqualTo(ORDER_SUMMARY);
        assertThat(saved.getNextEventNumber()).isEqualTo(7L);

        // save（已存在）→ 原位更新位置计数（同键 MERGE 不新增行）
        positions.save(new DefaultProjectionPosition(ORDER_SUMMARY, 9L));
        assertThat(positions.findByStreamId(ORDER_SUMMARY))
                .hasValueSatisfying(position -> assertThat(position.getNextEventNumber()).isEqualTo(9L));
        assertThat(positions.findAll()).hasSize(1);

        // deleteByStreamId → 行删除、findAll 归空；再删缺行静默成功
        positions.deleteByStreamId(ORDER_SUMMARY);
        assertThat(positions.findByStreamId(ORDER_SUMMARY)).isEmpty();
        assertThat(positions.findAll()).isEmpty();
        positions.deleteByStreamId(ORDER_SUMMARY);
        assertThat(positions.findAll()).isEmpty();
    }
}
