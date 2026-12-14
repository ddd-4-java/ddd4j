package io.ddd4j.data.event.store.mybatis;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that a failed lazy schema creation can be retried.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MybatisInitializationRetryTest {

    /**
     * 验证<code>store.readAll(0, 10)</code> 抛出 <code>RuntimeException.class</code>，<code>store.readAll(0, 10).isEmpty()</code>为真，<code>attempts.get()</code> 等于 <code>2</code>。
     */
    @Test
    void failedSchemaCreationShouldRetryOnNextOperation() {
        TestDatabase database = TestDatabase.create("jdbc:h2:mem:database_init_retry_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        AtomicInteger attempts = new AtomicInteger();
        database.observe(new TestDatabase.Observer() {
            @Override
            public void logBeforeExecution(String sql) {
                if (sql.toUpperCase().startsWith("CREATE TABLE")
                        && attempts.incrementAndGet() == 1) {
                    throw new IllegalStateException("temporary schema creation failure");
                }
            }
        });
        MybatisEventStore store = new MybatisEventStore(database);

        assertThrows(RuntimeException.class, () -> store.readAll(0, 10));
        assertTrue(store.readAll(0, 10).isEmpty());
        assertEquals(2, attempts.get());
    }
}
