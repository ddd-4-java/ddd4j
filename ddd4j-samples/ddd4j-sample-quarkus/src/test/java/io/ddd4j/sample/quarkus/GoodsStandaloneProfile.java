package io.ddd4j.sample.quarkus;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 独立商品示例依旧单独运行其回归用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class GoodsStandaloneProfile implements QuarkusTestProfile {
    /**
     * 通过 <code>Collections.singletonMap()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>Collections.singletonMap("sample.goods.standalone", "true")</code>
     */
    @Override
    public Map<String, String> getConfigOverrides() {
        return Collections.singletonMap("sample.goods.standalone", "true");
    }

    /**
     * 独立商品路由与订单路由分开启用，宿主引导时仍须为 Panache 提供真实数据源。
     *
     * @return 仅在独立商品测试期间运行的 MySQL 测试资源
     */
    @Override
    public List<TestResourceEntry> testResources() {
        return Collections.singletonList(new TestResourceEntry(CatalogDatabaseResource.class));
    }
}
