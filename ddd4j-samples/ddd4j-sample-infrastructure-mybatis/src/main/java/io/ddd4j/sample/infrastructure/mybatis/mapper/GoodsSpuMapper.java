package io.ddd4j.sample.infrastructure.mybatis.mapper;

import io.ddd4j.data.mybatis.repository.MybatisCrudMapper;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.infrastructure.mybatis.entity.GoodsSpuPO;
import org.apache.ibatis.annotations.*;

import java.io.Serializable;
import java.util.List;

import static io.ddd4j.sample.infrastructure.mybatis.MybatisTradeSession.TENANT;

/**
 * goods_spu 的租户内读写。租户由当前事务绑定。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface GoodsSpuMapper extends MybatisCrudMapper<GoodsSpuPO> {
    /**
     * 写入本次交易的业务行，回填 MySQL 生成的主键。
     *
     * @param row 当前租户待写入的业务行
     * @return 插入行数
     */
    @Insert("INSERT INTO goods_spu (tenant_id, spu_code, spu_name, product_kind, category_id, image_urls, applicable_shop_ids,\n" +
                    "        review_state, review_note, is_visible, is_on_sale, created_time, created_by, updated_by)\n" +
                    "VALUES (#{tenantId}, #{spuCode}, #{spuName}, #{productKind}, #{categoryId}, #{imageUrls},\n" +
                    "        #{applicableShopIds}, #{reviewState}, #{reviewNote}, #{isVisible}, #{isOnSale}, #{createdTime},\n" +
                    "        #{createdBy}, #{updatedBy})\n")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(GoodsSpuPO row);

    @Override
    @Select("<script>" + TENANT + "SELECT * FROM goods_spu WHERE tenant_id = #{scopeTenant} AND id = #{id} AND deleted = 0</script>")
    GoodsSpuPO selectById(Serializable id);

    @Override
    @Select("<script>" + TENANT + "SELECT * FROM goods_spu WHERE tenant_id = #{scopeTenant} AND deleted = 0</script>")
    List<GoodsSpuPO> selectList();

    @Override
    @Update("<script>" + TENANT + "UPDATE goods_spu SET spu_name = #{spuName}, review_state = #{reviewState}, is_visible = #{isVisible}, is_on_sale = #{isOnSale},\n" +
                    "    updated_time = #{updatedTime}, updated_by = #{updatedBy}\n" +
                    "WHERE tenant_id = #{scopeTenant} AND id = #{id} AND deleted = 0\n" + "</script>")
    int updateById(GoodsSpuPO row);

    @Override
    @Update("<script>" + TENANT + "UPDATE goods_spu SET deleted = 1, updated_time = CURRENT_TIMESTAMP(3) WHERE tenant_id = #{scopeTenant} AND id = #{id} AND deleted = 0</script>")
    int deleteById(Serializable id);

    /**
     * 在交易事务内锁定匹配门店的商品和报价。
     *
     * @param tenant  当前交易的租户编号
     * @param shopId  下单门店编号
     * @param skuCode 门店内的规格编码
     * @return 已锁定的报价，不可售时为空
     */
    GoodsSkuOffer offer(@Param("tenant") String tenant, @Param("shopId") long shopId,
                        @Param("skuCode") String skuCode);

    /**
     * 锁定当前商品主行，串行化同一商品的规格变更。
     *
     * @param tenant 当前租户
     * @param code   商品编码
     * @return 尚未删除的主行
     */
    GoodsSpuPO lockByCode(@Param("tenant") String tenant, @Param("code") String code);

    /**
     * 标记商品已删除并记录操作人。
     *
     * @param tenant   当前租户
     * @param id       商品主键
     * @param operator 操作人
     * @return 影响行数
     */
    int removeGoods(@Param("tenant") String tenant, @Param("id") Long id, @Param("operator") long operator);
}
