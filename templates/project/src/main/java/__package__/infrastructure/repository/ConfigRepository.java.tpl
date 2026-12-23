package @@package@@.infrastructure.repository;

import @@package@@.domain.model.Config;
import @@package@@.domain.query.ConfigQuery;
import @@package@@.infrastructure.entity.ConfigRow;
import @@package@@.infrastructure.mapper.ConfigMapper;
import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;

/**
 * 当前持久化技术的仓储契约。领域模型不引用该接口。
 *
 * @author PartMe.AI
 */
public interface ConfigRepository
        extends MybatisAggregateRepository<ConfigMapper, Config, ConfigRow, ConfigQuery, Long> {
}
