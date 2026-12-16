package io.ddd4j.sample.infrastructure.mybatisplus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.GoodsSpuPO;
import org.apache.ibatis.annotations.Param;

/**
 * goods_spu 的租户内读写。租户条件由当前会话的拦截器补齐。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface GoodsSpuMapper extends BaseMapper<GoodsSpuPO> {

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
