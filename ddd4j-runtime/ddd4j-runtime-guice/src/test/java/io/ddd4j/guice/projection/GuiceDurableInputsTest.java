package io.ddd4j.guice.projection;

import com.google.inject.AbstractModule;
import com.google.inject.CreationException;
import com.google.inject.Guice;
import com.google.inject.TypeLiteral;
import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.guice.module.GuiceDddModule;
import io.ddd4j.guice.module.GuiceProjectionModule;
import io.ddd4j.guice.repository.GuiceInMemoryProjectionPositionRepository;
import io.ddd4j.guice.repository.GuiceJdbcProjectionPositionRepository;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 Guice 启用持久投影时拒绝内存仓储和空读取器。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class GuiceDurableInputsTest {
    /**
     * 启动时拒绝两种内存仓储和空操作读取器。
     */
    @Test
    void rejectsBothMemoryRepositoriesAndTheNoopReaderAtStartup() {
        EventChunkReader<Object> reader = (stream, from, size, types) -> EventChunk.empty(from);
        assertRejected(new InMemoryProjectionPositionRepository(), reader, "durable positions");
        assertRejected(new GuiceInMemoryProjectionPositionRepository(), reader, "durable positions");
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:guice_durable_inputs");
        assertRejected(new GuiceJdbcProjectionPositionRepository(source), new NoopEventChunkReader<>(),
                "real event source");
    }

    /**
     * 验证启动时拒绝不能提供持久化语义的投影组件。
     *
     * @param positions 启动时待校验的检查点仓储
     * @param reader    启动时待校验的事件读取器
     * @param expected  预期包含在启动异常中的提示
     */
    private void assertRejected(ProjectionPositionRepository positions, EventChunkReader<Object> reader,
                                String expected) {
        CreationException failure = assertThrows(CreationException.class, () -> Guice.createInjector(
                GuiceDddModule.basic(), new GuiceProjectionModule(List.of()), new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(ProjectionPositionRepository.class).toInstance(positions);
                        bind(new TypeLiteral<EventChunkReader<Object>>() {
                        }).toInstance(reader);
                    }
                }));
        assertTrue(failure.getMessage().contains(expected), failure::getMessage);
    }
}
