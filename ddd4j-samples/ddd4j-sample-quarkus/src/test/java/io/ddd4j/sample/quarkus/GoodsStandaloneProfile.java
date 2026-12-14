package io.ddd4j.sample.quarkus;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.Collections;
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
}
