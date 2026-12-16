package io.ddd4j.sample.infrastructure.jpa;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 在同一个事务入口检验商品维护、批量加载和操作人隔离。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class CatalogMaintenanceTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    @Test
    void scopedPageAndSkuChangesKeepIdentityAndAudit() {
        try (ThreadContext.Scope scope = ThreadContext.open();
             TradeSession.Transactions tx = CatalogDatabase.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())) {
            ThreadContext.set("sample.operatorId", 41L);
            GoodsSpu old = tx.execute("north", rows -> rows.goods().save(GoodsSpu.listPackage("north", "G1",
                    "午餐", 1L, GoodsSku.unlimited("north", "S1", "小份", 100L))));
            assertEquals(41L, old.getCreatedBy());
            assertEquals(41L, old.getSkus().get(0).getCreatedBy());
            ThreadContext.set("sample.operatorId", 42L);
            GoodsSpu changed = tx.execute("north", rows -> {
                GoodsSpu locked = rows.goods().lockByCode("G1");
                return rows.goods().replace(locked.rename("新品午餐").changePrices(ImmutableMap.of("S1", 150L))
                        .addSkus(ImmutableList.of(GoodsSku.unlimited("north", "S2", "大份", 200L))));
            });
            assertEquals(41L, changed.getCreatedBy());
            assertEquals(42L, changed.getUpdatedBy());
            assertEquals(2, changed.getSkus().size());
            assertEquals(150L, changed.getSkus().get(0).getSalePriceCent());
            assertEquals(42L, changed.getSkus().get(0).getUpdatedBy());
            assertEquals(42L, changed.getSkus().get(1).getCreatedBy());
            assertThrows(NoSuchElementException.class,
                    () -> tx.execute("south", rows -> rows.goods().lockByCode("G1")));
            assertThrows(IllegalStateException.class, () -> tx.execute("north", rows -> {
                rows.goods().deleteGoods(rows.goods().lockByCode("G1"));
                throw new IllegalStateException("模拟业务失败");
            }));
            Page<GoodsSpu> page = tx.execute("north", rows -> {
                GoodsSpuQuery query = new GoodsSpuQuery("north", null);
                query.like(GoodsSpu::getSpuName, "餐");
                query.orderByDesc(GoodsSpu::getId);
                query.current(1).size(2);
                return query.page();
            });
            assertEquals(1, page.getTotal());
            assertEquals(2, page.getRecords().get(0).getSkus().size());
            GoodsSpu reduced = tx.execute("north", rows -> {
                GoodsSpu locked = rows.goods().lockByCode("G1");
                return rows.goods().replace(locked.removeSku("S1"));
            });
            assertEquals(ImmutableList.of("S2"), reduced.getSkus().stream().map(GoodsSku::getSkuCode).collect(Collectors.toList()));
            tx.execute("north", rows -> {
                rows.goods().deleteGoods(rows.goods().lockByCode("G1"));
                return null;
            });
            assertThrows(NoSuchElementException.class, () -> tx.execute("north", rows -> rows.goods().findByCode("G1")));
        }
    }
}
