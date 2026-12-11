package io.ddd4j.guice.projection;

import java.util.Collections;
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

import static org.junit.jupiter.api.Assertions.*;

class GuiceDurableInputsTest {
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

    private void assertRejected(ProjectionPositionRepository positions, EventChunkReader<Object> reader,
                                String expected) {
        CreationException failure = assertThrows(CreationException.class, () -> Guice.createInjector(
                GuiceDddModule.basic(), new GuiceProjectionModule(Collections.emptyList()), new AbstractModule() {
                    @Override
                    protected void configure() {
                        bind(ProjectionPositionRepository.class).toInstance(positions);
                        bind(new TypeLiteral<EventChunkReader<Object>>() {}).toInstance(reader);
                    }
                }));
        assertTrue(failure.getMessage().contains(expected), failure::getMessage);
    }
}
