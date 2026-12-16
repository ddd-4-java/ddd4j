package io.ddd4j.sample.infrastructure.r2dbc.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.data.r2dbc.repository.R2dbcStatements;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.infrastructure.CatalogRows;
import io.ddd4j.sample.infrastructure.CatalogWrites;
import io.ddd4j.sample.infrastructure.SkuChanges;
import io.ddd4j.sample.infrastructure.r2dbc.entity.GoodsSkuPO;
import io.ddd4j.sample.infrastructure.r2dbc.entity.GoodsSpuPO;
import io.ddd4j.sample.infrastructure.r2dbc.repository.R2dbcGoodsSpuRepository;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * 通过当前事务连接读写 GoodsSpu，按一批父键加载明细，查询与分页复用基础仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcGoodsSpuRepositoryImpl
        extends BaseRepositoryImpl<GoodsSpu, GoodsSpuPO, GoodsSpuQuery, Long>
        implements R2dbcGoodsSpuRepository {

    /**
     * 事务工厂创建后绑定当前连接，避免在全局注册表保存连接。
     */
    public R2dbcGoodsSpuRepositoryImpl() {
        super(Scope.SCOPED);
    }

    @Override
    public GoodsSpuPO toPersistenceObject(GoodsSpu model) {
        GoodsSpuPO row = new GoodsSpuPO();
        row.copyFrom(model);
        row.setId(model.id());
        return row;
    }

    @Override
    public GoodsSpu toModel(GoodsSpuPO row) {
        return row.restoreHeader();
    }

    @Override
    public Mono<GoodsSpu> save(GoodsSpu model) {
        if (Objects.nonNull(model.id()) || !tenantId.equals(model.getTenantId())) {
            return Mono.error(new IllegalArgumentException("只允许在当前租户新增聚合"));
        }
        return Mono.deferContextual(context -> {
            long operator = context.getOrDefault(CatalogRows.OPERATOR_ID, 0L);
            GoodsSpuPO row = toPersistenceObject(model);
            row.setCreatedBy(operator);
            return insertData(row).flatMap(parent -> Flux.fromIterable(model.getSkus())
                    .concatMap(item -> insertDetail(parent.getId(), item, operator))
                    .then(Mono.defer(() -> findById(parent.getId()))));
        });
    }

    /**
     * 在当前连接上写入一条规格，沿用主行写入时的操作人。
     *
     * @param id       商品主键
     * @param item     待新增的规格
     * @param operator 当前操作人编号
     * @return 插入行数
     */
    private Mono<Long> insertDetail(Long id, GoodsSku item, long operator) {
        GoodsSkuPO row = new GoodsSkuPO();
        row.copyFrom(item, id);
        return R2dbcStatements.execute(connection, "INSERT INTO goods_sku (tenant_id, spu_id, sku_code, sku_name, sale_price_cent, list_price_cent, stock_mode, stock_limit, created_by)\n" +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)\n", statement -> {
            R2dbcStatements.bindNullable(statement, 0, row.getTenantId(), String.class);
            R2dbcStatements.bindNullable(statement, 1, row.getSpuId(), Long.class);
            R2dbcStatements.bindNullable(statement, 2, row.getSkuCode(), String.class);
            R2dbcStatements.bindNullable(statement, 3, row.getSkuName(), String.class);
            R2dbcStatements.bindNullable(statement, 4, row.getSalePriceCent(), Long.class);
            R2dbcStatements.bindNullable(statement, 5, row.getListPriceCent(), Long.class);
            R2dbcStatements.bindNullable(statement, 6, row.getStockMode(), String.class);
            R2dbcStatements.bindNullable(statement, 7, row.getStockLimit(), Long.class);
            return statement.bind(8, operator);
        });
    }

    @Override
    public Mono<GoodsSpu> findById(Long id) {
        return withDetails(super.findById(id).flux()).singleOrEmpty();
    }

    @Override
    public Flux<GoodsSpu> findByIds(Collection<Long> ids) {
        return withDetails(super.findByIds(ids));
    }

    @Override
    public Flux<GoodsSpu> list() {
        return withDetails(super.list());
    }

    @Override
    public Mono<GoodsSpu> findFirst(Query<GoodsSpu> query) {
        return withDetails(super.findFirst(query).flux()).singleOrEmpty();
    }

    @Override
    public Flux<GoodsSpu> findList(Query<GoodsSpu> query) {
        return withDetails(super.findList(query));
    }

    /**
     * 先分页查询商品主行，再按本页主键批量读取规格。
     *
     * @param query 当前租户内的筛选、排序和分页条件
     * @return 包含完整商品聚合与主行总数的分页结果
     */
    @Override
    public Mono<Page<GoodsSpu>> page(Query<GoodsSpu> query) {
        return super.page(query).flatMap(page -> withDetails(Flux.fromIterable(page.getRecords())).collectList()
                .map(records -> Page.succeed(records, page.getTotal(), page.getCurrent(), page.getSize())));
    }

    private Flux<GoodsSpu> withDetails(Flux<GoodsSpu> masters) {
        return withDetails(masters, false);
    }

    private Flux<GoodsSpu> withDetails(Flux<GoodsSpu> masters, boolean lock) {
        // 必须先消费完主结果集，再复用同一连接读子表。
        return masters.collectList().flatMapMany(rows -> Flux.fromIterable(rows).buffer(256).concatMap(batch -> {
            String markers = String.join(",", Collections.nCopies(batch.size(), "?"));
            Statement query = connection.createStatement("SELECT * FROM goods_sku WHERE tenant_id=? AND deleted=0"
                    + " AND spu_id IN (" + markers + ") ORDER BY spu_id, id"
                    + (lock ? " FOR UPDATE" : "")).bind(0, tenantId);
            for (int i = 0; i < batch.size(); i++) {
                query.bind(i + 1, batch.get(i).id());
            }
            return Flux.from(query.execute()).concatMap(result -> result.map((row, metadata) -> readDetail(row)))
                    .collectMultimap(GoodsSku::getSpuId)
                    .flatMapMany(details -> Flux.fromIterable(batch).map(parent -> {
                        GoodsSpuPO row = toPersistenceObject(parent);
                        row.setCreatedBy(parent.getCreatedBy());
                        row.setCreatedTime(parent.getCreatedTime());
                        row.setUpdatedBy(parent.getUpdatedBy());
                        row.setUpdatedTime(parent.getUpdatedTime());
                        row.setDeleted(parent.getDeleted().byteValue());
                        return row.restore(ImmutableList.copyOf(details.getOrDefault(parent.id(), ImmutableList.of())));
                    }));
        }));
    }

    private GoodsSku readDetail(Row row) {
        GoodsSkuPO item = new GoodsSkuPO();
        item.setId(row.get("id", Long.class));
        item.setTenantId(row.get("tenant_id", String.class));
        item.setSpuId(row.get("spu_id", Long.class));
        item.setSkuCode(row.get("sku_code", String.class));
        item.setSkuName(row.get("sku_name", String.class));
        item.setSalePriceCent(row.get("sale_price_cent", Long.class));
        item.setListPriceCent(row.get("list_price_cent", Long.class));
        item.setStockMode(row.get("stock_mode", String.class));
        item.setStockLimit(row.get("stock_limit", Long.class));
        item.setCreatedBy(row.get("created_by", Long.class));
        item.setCreatedTime(row.get("created_time", LocalDateTime.class));
        item.setUpdatedBy(row.get("updated_by", Long.class));
        item.setUpdatedTime(row.get("updated_time", LocalDateTime.class));
        item.setDeleted(row.get("deleted", Byte.class));
        return item.restore();
    }

    @Override
    public Mono<GoodsSpu> findByCode(String code) {
        return findFirst(new GoodsSpuQuery(tenantId, code));
    }

    @Override
    public Mono<GoodsSkuOffer> findOffer(long shopId, String skuCode) {
        requireTransaction();
        Statement query = connection.createStatement("SELECT s.id, g.spu_name, s.sku_name, s.sale_price_cent\n" +
                        "FROM goods_sku s JOIN goods_spu g ON g.tenant_id=s.tenant_id AND g.id=s.spu_id\n" +
                        "WHERE s.tenant_id=? AND s.sku_code=? AND s.deleted=0 AND g.deleted=0\n" +
                        "  AND g.is_on_sale=1 AND s.stock_mode='UNLIMITED' AND s.sale_price_cent IS NOT NULL\n" +
                        "  AND JSON_CONTAINS(g.applicable_shop_ids, JSON_QUOTE(CAST(? AS CHAR)))\n" +
                        "FOR SHARE\n").bind(0, tenantId).bind(1, skuCode).bind(2, shopId);
        return Flux.from(query.execute()).concatMap(result -> result.map((row, metadata) ->
                new GoodsSkuOffer(row.get(0, Long.class), row.get(1, String.class),
                        row.get(2, String.class), row.get(3, Long.class)))).singleOrEmpty();
    }

    /**
     * 先锁定主行，再在同一连接上读取商品和有效规格。
     *
     * @param spuCode 当前租户的商品编码
     * @return 包含有效规格的商品，不存在时返回空发布者
     */
    @Override
    public Mono<GoodsSpu> lockByCode(String spuCode) {
        return Mono.defer(() -> {
            requireTransaction();
            Statement lock = connection.createStatement(
                            "SELECT * FROM goods_spu WHERE tenant_id=? AND spu_code=? AND deleted=0 FOR UPDATE")
                    .bind(0, tenantId).bind(1, spuCode);
            Flux<GoodsSpu> locked = Flux.from(lock.execute())
                    .concatMap(result -> result.map((row, metadata) -> readLockedHeader(row)));
            return withDetails(locked, true).singleOrEmpty();
        });
    }

    /**
     * 使用加锁查询本次返回的主行，不能通过普通读重新取得事务开始时的历史状态。
     *
     * @param row 加锁查询返回的商品主行，包含本次更新所依据的状态和审计字段
     */
    private GoodsSpu readLockedHeader(Row row) {
        GoodsSpuPO parent = new GoodsSpuPO();
        parent.setId(row.get("id", Long.class));
        parent.setSpuCode(row.get("spu_code", String.class));
        parent.setSpuName(row.get("spu_name", String.class));
        parent.setProductKind(row.get("product_kind", String.class));
        parent.setCategoryId(row.get("category_id", Long.class));
        parent.setImageUrls(row.get("image_urls", String.class));
        parent.setApplicableShopIds(row.get("applicable_shop_ids", String.class));
        parent.setReviewState(row.get("review_state", String.class));
        parent.setReviewNote(row.get("review_note", String.class));
        parent.setIsVisible(row.get("is_visible", Integer.class));
        parent.setIsOnSale(row.get("is_on_sale", Integer.class));
        parent.setTenantId(row.get("tenant_id", String.class));
        parent.setCreatedBy(row.get("created_by", Long.class));
        parent.setCreatedTime(row.get("created_time", LocalDateTime.class));
        parent.setUpdatedBy(row.get("updated_by", Long.class));
        parent.setUpdatedTime(row.get("updated_time", LocalDateTime.class));
        parent.setDeleted(row.get("deleted", Byte.class));
        return parent.restoreHeader();
    }

    /**
     * 在同一连接上顺序更新主行、变更规格、移除旧规格和插入新规格。
     *
     * @param model 经领域操作修改的已锁定商品
     * @return 重新查询的商品，包含新规格主键和审计信息
     */
    @Override
    public Mono<GoodsSpu> replace(GoodsSpu model) {
        return Mono.deferContextual(context -> lockByCode(model.getSpuCode())
                .switchIfEmpty(Mono.error(new NoSuchElementException("商品不存在")))
                .flatMap(current -> {
                    SkuChanges changes = new SkuChanges(current, model);
                    long operator = context.getOrDefault(CatalogRows.OPERATOR_ID, 0L);
                    GoodsSpuPO row = toPersistenceObject(model);
                    row.setUpdatedBy(operator);
                    return updateDataById(model.id(), row)
                            .switchIfEmpty(Mono.error(new NoSuchElementException("商品不存在")))
                            .thenMany(Flux.fromIterable(changes.getUpdated())
                                    .concatMap(item -> updateSku(model.id(), item, operator)))
                            .thenMany(Flux.fromIterable(changes.getRemoved())
                                    .concatMap(id -> removeSku(model.id(), id, operator)))
                            .thenMany(Flux.fromIterable(changes.getInserted())
                                    .concatMap(item -> insertDetail(model.id(), item, operator)))
                            .then(Mono.defer(() -> findById(model.id())));
                }));
    }

    /**
     * 仅更新当前租户和商品下的一条有效规格。
     *
     * @param spuId    商品主键
     * @param item     已通过归属检查的规格
     * @param operator 当前操作人编号
     * @return 受影响行数
     */
    private Mono<Long> updateSku(Long spuId, GoodsSku item, long operator) {
        return R2dbcStatements.execute(connection, "UPDATE goods_sku SET sku_name=?, sale_price_cent=?, list_price_cent=?, stock_mode=?, stock_limit=?,\n" +
                        "    updated_time=CURRENT_TIMESTAMP(3), updated_by=?\n" +
                        "WHERE tenant_id=? AND spu_id=? AND id=? AND deleted=0\n", statement -> {
            R2dbcStatements.bindNullable(statement, 0, item.getSkuName(), String.class);
            R2dbcStatements.bindNullable(statement, 1, item.getSalePriceCent(), Long.class);
            R2dbcStatements.bindNullable(statement, 2, item.getListPriceCent(), Long.class);
            R2dbcStatements.bindNullable(statement, 3, item.getStockMode(), String.class);
            R2dbcStatements.bindNullable(statement, 4, item.getStockLimit(), Long.class);
            return statement.bind(5, operator).bind(6, tenantId).bind(7, spuId).bind(8, item.id());
        }).map(this::requireOne);
    }

    /**
     * 保留历史成交引用的规格主键，将有效规格标记为已删除。
     *
     * @param spuId    商品主键
     * @param id       规格主键
     * @param operator 当前操作人编号
     * @return 受影响行数
     */
    private Mono<Long> removeSku(Long spuId, Long id, long operator) {
        return R2dbcStatements.execute(connection, "UPDATE goods_sku SET deleted=1, updated_time=CURRENT_TIMESTAMP(3), updated_by=?\n" +
                        "WHERE tenant_id=? AND spu_id=? AND id=? AND deleted=0\n", statement -> statement.bind(0, operator).bind(1, tenantId)
                .bind(2, spuId).bind(3, id)).map(this::requireOne);
    }

    /**
     * 确保单行写入确实命中，未命中时向上游发出错误以回滚事务。
     *
     * @param count 数据库返回的受影响行数
     * @return 校验通过的行数
     */
    private Long requireOne(Long count) {
        if (count != 1L) {
            throw new NoSuchElementException("商品或规格不存在");
        }
        return count;
    }

    /**
     * 校验租户和商品标识，在同一事务内逻辑删除主行及有效规格。
     *
     * @param model 已锁定的商品聚合
     * @return 主行及规格全部标记后完成的发布者
     */
    @Override
    public Mono<Void> deleteGoods(GoodsSpu model) {
        return Mono.deferContextual(context -> lockByCode(model.getSpuCode())
                .switchIfEmpty(Mono.error(new NoSuchElementException("商品不存在")))
                .flatMap(current -> {
                    SkuChanges.requireIdentity(current, model);
                    long operator = context.getOrDefault(CatalogRows.OPERATOR_ID, 0L);
                    return R2dbcStatements.execute(connection, "UPDATE goods_sku SET deleted=1, updated_time=CURRENT_TIMESTAMP(3), updated_by=?\n" +
                                    "WHERE tenant_id=? AND spu_id=? AND deleted=0\n", statement -> statement.bind(0, operator).bind(1, tenantId).bind(2, model.id()))
                            .then(Mono.defer(() -> R2dbcStatements.execute(connection, "UPDATE goods_spu SET deleted=1, updated_time=CURRENT_TIMESTAMP(3), updated_by=?\n" +
                                            "WHERE tenant_id=? AND id=? AND deleted=0\n", statement -> statement.bind(0, operator).bind(1, tenantId).bind(2, model.id()))))
                            .map(this::requireOne).then();
                }));
    }

    @Override
    public Mono<Boolean> update(GoodsSpu model, Query<GoodsSpu> query) {
        return Mono.defer(() -> {
            requireTransaction();
            CatalogWrites.requireFilter(query);
            return findList(query).any(row -> row.id().equals(model.id()))
                    .flatMap(matches -> matches ? updateById(model).hasElement() : Mono.just(false));
        });
    }

    @Override
    public Mono<Integer> updateBatchById(Collection<GoodsSpu> models) {
        return Flux.defer(() -> Flux.fromIterable(ImmutableList.copyOf(models)).concatMap(this::updateById))
                .count().map(Math::toIntExact);
    }

    @Override
    public Mono<Boolean> removeById(Long id) {
        return deleteById(id).map(affected -> affected > 0);
    }

    @Override
    public Mono<GoodsSpu> updateById(GoodsSpu model) {
        return replace(model);
    }

    @Override
    public Mono<Integer> deleteById(Long id) {
        return findById(id).flatMap(model -> deleteGoods(model).thenReturn(1)).defaultIfEmpty(0);
    }
}
