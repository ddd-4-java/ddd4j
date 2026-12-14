package io.ddd4j.sample.quarkus.satoken;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.Collections;
import java.util.Map;

/**
 * 实现 <code>QuarkusTestProfile</code>，供测试调用 <code>getConfigOverrides()</code> 并观察结果。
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
