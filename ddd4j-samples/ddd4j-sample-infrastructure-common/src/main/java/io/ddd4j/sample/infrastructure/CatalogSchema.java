package io.ddd4j.sample.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * 同步和响应式启动入口共用的四表 DDL。每条建表语句由独占的行尾分号结束。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogSchema {
    /**
     * 两种连接都在四表初始化后检查订单表，重复启动不能重复执行迁移。
     */
    public static final String RECEIPT_COLUMNS = """
            SELECT CASE WHEN COUNT(*) = 0 THEN 0
                   WHEN COUNT(*) = 3 AND SUM(CASE WHEN IS_NULLABLE = 'YES' AND (
                       (COLUMN_NAME = 'payment_key_hash' AND DATA_TYPE = 'char' AND CHARACTER_MAXIMUM_LENGTH = 64)
                       OR (COLUMN_NAME = 'payment_confirmed_by' AND DATA_TYPE = 'bigint')
                       OR (COLUMN_NAME = 'payment_confirmed_time' AND DATA_TYPE = 'datetime' AND DATETIME_PRECISION = 3)
                   ) THEN 1 ELSE 0 END) = 3 THEN 3 ELSE -1 END
            FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'trade_order'
            AND COLUMN_NAME IN ('payment_key_hash','payment_confirmed_by','payment_confirmed_time')
            """;

    private CatalogSchema() {
    }

    /**
     * 读取随样例发布的固定脚本，保留表与字段注释内的标点。
     *
     * @return 按依赖顺序排列的建表语句
     */
    public static List<String> statements() {
        String ddl = read("V1_0_0__catalog_trade.sql").replace("CREATE TABLE ", "CREATE TABLE IF NOT EXISTS ");
        return List.of(ddl.strip().split(";\\s*(?:\\R|$)"));
    }

    /**
     * 只接收完整旧版或完整新版，避免把人工修改过的半套列当作迁移成功。
     *
     * @param count 当前已有的支付凭据列数
     * @return 本次启动所需的固定迁移语句
     */
    public static List<String> paymentMigration(long count) {
        if (count == 3) {
            return List.of();
        }
        if (count != 0) {
            throw new IllegalStateException("订单支付凭据列缺失或类型不匹配，需先核对 V1_0_1 迁移");
        }
        return List.of(read("V1_0_1__trade_order_payment_receipt.sql").strip());
    }

    private static String read(String script) {
        try (InputStream input = Objects.requireNonNull(CatalogSchema.class.getResourceAsStream(
                "/db/catalog-trade/" + script))) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException("读取商品交易表结构失败", failure);
        }
    }
}
