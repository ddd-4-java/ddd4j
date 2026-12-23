package @@package@@.domain.query;

import @@package@@.domain.model.Config;
import io.ddd4j.core.cqrs.query.Query;
import lombok.Getter;
import lombok.Setter;

/**
 * 按编码或父配置筛选当前租户的可见配置。
 *
 * @author PartMe.AI
 */
@Getter
@Setter
public final class ConfigQuery extends Query<Config> {
    private String configCode;
    private Long parentId;
}
