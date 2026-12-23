package @@package@@.infrastructure.repository.impl;

import @@package@@.domain.model.Config;
import @@package@@.domain.query.ConfigQuery;
import @@package@@.infrastructure.entity.ConfigRow;
import @@package@@.infrastructure.mapper.ConfigMapper;
import @@package@@.infrastructure.repository.ConfigRepository;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 继承全部普通读写。仅绑定本次会话，并按需加载父配置编码。
 *
 * @author PartMe.AI
 */
public final class ConfigRepositoryImpl
        extends BaseRepositoryImpl<ConfigMapper, Config, ConfigRow, ConfigQuery, Long>
        implements ConfigRepository {

    /**
     * 会话 Mapper 只能在所属事务内使用。
     *
     * @param mapper 本次事务的主表映射器
     */
    public ConfigRepositoryImpl(ConfigMapper mapper) {
        super(Scope.SCOPED);
        setBaseMapper(mapper);
        setBatchFillHandler(this::fillParents, 100);
    }

    private void fillParents(Query<Config> query, List<Config> rows) {
        if (!query.fill("parent")) {
            return;
        }
        Set<Long> ids = rows.stream().map(Config::getParentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, String> codes = getBaseMapper().selectByIds(ids).stream()
                .collect(Collectors.toMap(ConfigRow::getId, ConfigRow::getConfigCode));
        rows.forEach(row -> row.setParentCode(codes.get(row.getParentId())));
    }
}
