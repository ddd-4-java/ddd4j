package io.ddd4j.core.invocation;

import io.ddd4j.annotation.invocation.CatchAndLog;
import io.ddd4j.core.api.R;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@CatchAndLog
class InvocationContractTest {
    @CatchAndLog
    public R<Void> pay() {
        return R.ok();
    }

    @Test
    void supportsBothInvocationBoundaries() throws Exception {
        assertTrue(getClass().isAnnotationPresent(CatchAndLog.class));
        assertTrue(getClass().getMethod("pay").isAnnotationPresent(CatchAndLog.class));
    }

    @Test
    void retainsFailureCodeAndRejectsInvalidFailures() {
        InvocationFailure failure = new InvocationFailure(41001, "订单不存在");
        assertEquals(41001, failure.getCode());
        assertEquals("订单不存在", failure.getMessage());
        assertThrows(NullPointerException.class, () -> new InvocationFailure(null, "error"));
        assertThrows(NullPointerException.class, () -> new InvocationFailure(1, null));
        InvocationExceptionTranslator translator = cause -> Optional.empty();
        assertFalse(translator.translate(new SecurityException()).isPresent());
        InvocationResponseHandler handler = (type, value) -> R.of(value.getCode(), value.getMessage());
        assertEquals(41001, ((R<?>) handler.handle(R.class, failure)).getCode());
    }
}
