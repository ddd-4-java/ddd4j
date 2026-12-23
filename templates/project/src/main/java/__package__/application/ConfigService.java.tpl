package @@package@@.application;

import @@package@@.domain.model.Config;
import @@package@@.domain.query.ConfigQuery;
import io.ddd4j.kit.lang.StrKit;

import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * 在宿主已绑定的事务中执行配置变更，保留严格唯一和只更新语义。
 *
 * @author PartMe.AI
 */
public final class ConfigService {
    private ConfigService() {
    }

    /**
     * 按当前租户内唯一的业务编码修改配置。
     *
     * @param code 业务编码
     * @param value 新值
     * @return 修改后的配置或重复请求命中的原配置
     * @throws IllegalArgumentException 编码或值为空白
     * @throws NoSuchElementException 配置不可见或更新时已不存在
     * @throws IllegalStateException 命中多条记录
     */
    public static Config changeValue(String code, String value) {
        if (StrKit.isBlank(code)) {
            throw new IllegalArgumentException("配置编码不能为空");
        }
        ConfigQuery query = new ConfigQuery();
        query.setConfigCode(code);
        Config config = query.findExactlyOne().orElseThrow(NoSuchElementException::new);
        if (!config.changeValue(value)) {
            return config;
        }
        Config updated = config.update();
        if (Objects.isNull(updated)) {
            throw new NoSuchElementException("配置已不可见");
        }
        return updated;
    }
}
