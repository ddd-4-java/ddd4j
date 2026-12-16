package io.ddd4j.sample.adapter.http.response;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import io.ddd4j.sample.client.command.UpdateGoodsCmd;
import io.ddd4j.sample.client.query.CatalogPageQuery;
import io.ddd4j.sample.domain.goods.exception.GoodsStateConflict;
import io.ddd4j.sample.domain.trade.exception.DuplicateTradeKey;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * 同步与响应式 HTTP 入口共用的金额校验和业务错误映射。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogResponse {
    private CatalogResponse() {
    }

    /**
     * 只接受能无损转换为长整数的分值。
     *
     * @param json 入口使用的 JSON 映射器
     * @param body 原始请求正文
     * @return 支付金额，单位为分
     * @throws JsonProcessingException 请求正文无法解析为 JSON
     */
    public static long paymentAmount(ObjectMapper json, String body) throws JsonProcessingException {
        JsonNode amount = json.readTree(body).path("paidAmountCent");
        if (!amount.isIntegralNumber() || !amount.canConvertToLong()) {
            throw new IllegalArgumentException("支付金额须为分值整数");
        }
        return amount.longValue();
    }

    /**
     * 未知错误交给宿主处理，避免将连接或内部错误误报为业务失败。
     *
     * @param error 业务或请求处理异常
     * @return 已知业务错误的 HTTP 状态和 JSON 正文
     */
    public static Reply failure(Throwable error) {
        if (error instanceof GoodsStateConflict || error instanceof TradeOrderStateConflict
                || error instanceof DuplicateTradeKey) {
            return error(409, error.getMessage());
        }
        if (error instanceof NoSuchElementException) {
            return error(404, Optional.ofNullable(error.getMessage()).orElse("记录不存在或规格在此门店不可售"));
        }
        if (error instanceof JsonProcessingException || error instanceof IllegalArgumentException
                || error instanceof ArithmeticException) {
            return error(400, "请求字段或金额无效");
        }
        if (error instanceof RuntimeException) {
            RuntimeException runtime = (RuntimeException) error;
            throw runtime;
        }
        throw new IllegalStateException(error);
    }

    private static Reply error(int status, String message) {
        return new Reply(status, JsonNodeFactory.instance.objectNode().put("error", message));
    }

    /**
     * 将各框架的原始查询参数转换成同一分页请求。
     *
     * @param name  商品名称筛选条件
     * @param state 订单状态筛选值
     * @param page  从 1 开始的页号
     * @param size  每页记录数
     * @return 带筛选条件的分页请求
     */
    public static CatalogPageQuery page(String name, String state, String page, String size) {
        CatalogPageQuery query = new CatalogPageQuery();
        query.setName(name);
        query.setState(state);
        if (Objects.nonNull(page)) {
            query.setPage(Integer.parseInt(page));
        }
        if (Objects.nonNull(size)) {
            query.setSize(Integer.parseInt(size));
        }
        return query;
    }

    /**
     * 只接受商品变更字段。
     *
     * @param json 宿主的 JSON 映射器
     * @param body 请求正文
     * @return 商品更新参数
     * @throws JsonProcessingException 请求正文无法解析为指定结构
     */
    public static UpdateGoodsCmd update(ObjectMapper json, String body) throws JsonProcessingException {
        UpdateGoodsCmd update = json.readValue(body, UpdateGoodsCmd.class);
        if (Objects.isNull(update)) {
            throw new IllegalArgumentException("缺少商品变更内容");
        }
        return update;
    }

    /**
     * 缺少上架标识时拒绝请求，避免将空值误作下架。
     *
     * @param json 宿主的 JSON 映射器
     * @param body 请求正文
     * @return 是否上架
     * @throws JsonProcessingException 请求正文无法解析为指定结构
     */
    public static boolean sale(ObjectMapper json, String body) throws JsonProcessingException {
        Boolean onSale = update(json, body).getOnSale();
        if (Objects.isNull(onSale)) {
            throw new IllegalArgumentException("缺少上下架状态");
        }
        return onSale;
    }

    /**
     * 与 Spring MVC 一致，批量查询体只接收业务编码数组。
     *
     * @param json 宿主的 JSON 映射器
     * @param body 请求正文
     * @return 待查询的商品编码列表
     * @throws JsonProcessingException 请求正文无法解析为指定结构
     */
    public static List<String> codes(ObjectMapper json, String body) throws JsonProcessingException {
        return json.readValue(body, new TypeReference<List<String>>() {
        });
    }
}
