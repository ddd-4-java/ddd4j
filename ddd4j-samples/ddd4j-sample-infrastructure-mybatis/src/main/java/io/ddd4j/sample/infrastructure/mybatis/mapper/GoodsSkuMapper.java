package io.ddd4j.sample.infrastructure.mybatis.mapper;

import io.ddd4j.sample.infrastructure.mybatis.entity.GoodsSkuPO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * goods_sku 的租户内读写。租户由当前事务绑定。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface GoodsSkuMapper {
    /**
     * 写入本次交易的业务行，回填 MySQL 生成的主键。
     *
     * @param row 当前租户待写入的业务行
     * @return 插入行数
     */
    @Insert("INSERT INTO goods_sku (tenant_id, spu_id, sku_code, sku_name, sale_price_cent, list_price_cent, stock_mode, stock_limit, created_by)\n" +
                    "VALUES (#{tenantId}, #{spuId}, #{skuCode}, #{skuName}, #{salePriceCent}, #{listPriceCent}, #{stockMode},\n" +
                    "        #{stockLimit}, #{createdBy})\n")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(GoodsSkuPO row);

    /**
     * 一次读取当前页全部主记录的子项。
     *
     * @param ids 本批主记录的主键
     * @return 按父键和明细顺序排列的有效子项
     */
    List<GoodsSkuPO> children(@Param("ids") List<Long> ids);

    /**
     * 父行加锁后读取对应的最新规格，避免可重复读事务沿用先前查询的旧快照。
     *
     * @param tenant 当前租户
     * @param spuId  已锁定的商品主键
     * @return 按主键排序的当前有效规格
     */
    List<GoodsSkuPO> lockChildren(@Param("tenant") String tenant, @Param("spuId") Long spuId);

    /**
     * 更新指定商品下的单条有效规格。
     *
     * @param sku 包含租户、商品和规格主键的持久化对象
     * @return 影响行数
     */
    int updateSku(GoodsSkuPO sku);

    /**
     * 按所属商品标记规格已删除。
     *
     * @param tenant   当前租户
     * @param spuId    商品主键
     * @param id       规格主键，空值表示该商品的全部有效规格
     * @param operator 操作人
     * @return 影响行数
     */
    int removeSku(@Param("tenant") String tenant, @Param("spuId") Long spuId,
                  @Param("id") Long id, @Param("operator") long operator);
}
