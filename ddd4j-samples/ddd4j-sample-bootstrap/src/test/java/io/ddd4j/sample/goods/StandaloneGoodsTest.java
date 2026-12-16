package io.ddd4j.sample.goods;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.sample.adapter.http.response.CatalogResponse;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.domain.goods.exception.GoodsStateConflict;
import io.ddd4j.sample.domain.goods.model.GoodsId;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.infrastructure.goods.InMemoryGoodsSpuRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同一商品聚合在独立 HTTP 演示中仍须遵守条件写入、库存和逻辑删除约束。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class StandaloneGoodsTest {
    private final InMemoryGoodsSpuRepository repository = new InMemoryGoodsSpuRepository();
    private final GoodsApplicationService service = new GoodsApplicationService(repository);

    @Test
    void lambdaAndDeclaredFieldsRestrictEveryWrite() {
        GoodsSpu first = service.create("A", "甲", BigDecimal.TEN, 2);
        GoodsSpu second = service.create("B", "乙", BigDecimal.ONE, 1);
        GoodsSpuQuery onlyFirst = new GoodsSpuQuery();
        onlyFirst.eq(GoodsSpu::getSpuCode, "A");
        assertEquals(ImmutableList.of(first), service.listQuery(onlyFirst));
        assertFalse(repository.update(second.rename("越界修改"), onlyFirst));
        assertTrue(repository.update(first.rename("甲改"), onlyFirst));
        assertEquals("甲改", repository.findByCode("A").getSpuName());
        assertFalse(repository.deleteByQuery(new GoodsSpuQuery("other", "A")));
        assertTrue(repository.deleteByQuery(onlyFirst));
        assertEquals(GoodsStatus.DELETED, GoodsStatus.of(repository.findById(first.id()).orElseThrow(NoSuchElementException::new)));
        assertEquals(second, repository.findByCode("B"));
        assertEquals(ImmutableList.of(second), service.listQuery(new GoodsSpuQuery().setSpuCode("B")));
        assertThrows(NoSuchElementException.class, () -> new InMemoryGoodsSpuRepository().updateById(first));
        assertEquals(2L, repository.count());
        assertEquals(1L, service.countQuery(new GoodsSpuQuery().setStatus(GoodsStatus.DRAFT)));
    }

    @Test
    void emptyAndUnsupportedConditionsNeverBecomeBulkWrites() {
        GoodsSpu product = service.create("A", "甲", BigDecimal.TEN, 2);
        GoodsSpuQuery empty = new GoodsSpuQuery();
        GoodsSpuQuery unsupported = new GoodsSpuQuery();
        unsupported.ne(GoodsSpu::getSpuCode, "A");
        GoodsSpuQuery alternatives = new GoodsSpuQuery();
        alternatives.ors("spuCode", "B");
        GoodsSpuQuery tenantOnly = new GoodsSpuQuery(product.getTenantId(), null);
        GoodsSpuQuery visibleOnly = new GoodsSpuQuery();
        visibleOnly.eq(GoodsSpu::getDeleted, 0);
        for (GoodsSpuQuery invalid : ImmutableList.of(empty, unsupported, alternatives, tenantOnly, visibleOnly)) {
            assertThrows(IllegalArgumentException.class, () -> repository.deleteByQuery(invalid));
            assertThrows(IllegalArgumentException.class, () -> repository.update(product.rename("错"), invalid));
        }
        assertEquals(ImmutableList.of(product), repository.findAll());
    }

    @Test
    void richUpdatePreservesStockAndDeletedStatusIsObservable() {
        GoodsSpu product = service.create("A", "甲", new BigDecimal("1.20"), 9);
        RepositoryRegistry.withRepository(GoodsSpu.class, repository, () -> {
            product.changePrices(ImmutableMap.of("A", 125L)).update();
            return null;
        });
        GoodsStateConflict conflict = assertThrows(GoodsStateConflict.class,
                () -> repository.replace(product.rename("旧快照")));
        assertEquals(409, CatalogResponse.failure(conflict).getStatus());
        GoodsSpu current = service.getByCode("A");
        assertEquals(125L, current.getSkus().get(0).getSalePriceCent());
        assertEquals(9L, current.getSkus().get(0).getStockLimit());
        assertEquals(1L, service.countQuery(new GoodsSpuQuery().setPriceMin(new BigDecimal("1.25"))));
        assertEquals(0L, service.countQuery(new GoodsSpuQuery().setPriceMax(new BigDecimal("1.24"))));
        GoodsId id = GoodsId.of(current.id());
        service.delete(id);
        assertEquals(GoodsStatus.DELETED, GoodsStatus.of(service.getById(id)));
        assertThrows(BizRuntimeException.class, () -> service.update(id, "不应复活", BigDecimal.ONE));
    }

    @Test
    void equalPricesHaveStablePagesAndSubCentAmountsAreRejected() {
        GoodsSpu first = service.create("A", "双份甲", BigDecimal.TEN, 1);
        GoodsSpu second = service.create("B", "双份乙", BigDecimal.TEN, 2);
        GoodsSpuQuery query = new GoodsSpuQuery().setNameLike("双份").setOrderBys("price_DESC");
        query.setSize(1);
        assertEquals(ImmutableList.of(first), service.pageQuery(query).getRecords());
        query.setCurrent(2);
        assertEquals(ImmutableList.of(second), service.pageQuery(query).getRecords());
        assertThrows(BizRuntimeException.class, () -> service.create("C", "丙", new BigDecimal("0.001"), 2));
        assertEquals(2, repository.count());
    }
}
