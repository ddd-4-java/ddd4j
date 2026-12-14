package io.ddd4j.data.external.region;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 三线地区解析输入空白处理契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class NestedRegionWhitespaceContractTest {

    /**
     * 验证查询前会去掉 IP 地址两端的全字宽空格（EM SPACE），底层服务收到 {@code 8.8.8.8}，查询结果为 {@code resolved}。
     */
    @Test
    void unicodeWhitespaceIsRemovedBeforeIpLookup() {
        AtomicReference<String> lookupIp = new AtomicReference<>();
        IpRegionTemplate lookup = new IpRegionTemplate() {
            @Override
            public String getRegion(String ip) {
                lookupIp.set(ip);
                return "resolved";
            }

            @Override
            public RegionAddress getRegionAddress(String ip) {
                return XdbSearcher.NOT_MATCH_REGION_ADDRESS;
            }

            @Override
            public RegionEnum getRegionByIp(String ip) {
                return RegionEnum.UK;
            }
        };
        NestedRegionTemplate template = new NestedRegionTemplate(RegionCache.none(), lookup, null);

        assertEquals("resolved", template.getLocationByIp("\u20038.8.8.8\u2003"));
        assertEquals("8.8.8.8", lookupIp.get());
    }
}
