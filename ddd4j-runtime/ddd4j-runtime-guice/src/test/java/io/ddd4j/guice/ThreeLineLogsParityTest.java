/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.guice;

import io.ddd4j.guice.module.GuiceLogsModule;
import com.google.common.base.Stopwatch;
import com.google.inject.Guice;
import io.ddd4j.core.constant.Constants;
import io.ddd4j.data.logs.ApiOperationLogProvider;
import io.swagger.v3.oas.annotations.Operation;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 检查实际 Guice 默认日志回调，不以非空 Bean 代替日志行为。
 */
class ThreeLineLogsParityTest {
    /**
     * \u5728\u6d4b\u8bd5\u6846\u67b6\u4e2d\u6267\u884c <code>Guice.createInjector()</code>\u3001<code>LogManager.getLogger()</code>\u3001<code>logger.getLevel()</code>\uff0c\u9a8c\u8bc1\u8be5\u573a\u666f\u3002
     * @throws Exception \u5f53\u524d\u7528\u4f8b\u51c6\u5907\u8d44\u6e90\u6216\u8c03\u7528\u6d4b\u8bd5\u5165\u53e3\u5931\u8d25
     */
    @Test
    void guiceDefaultProviderEmitsSuccessAndFailureAccessLogs() throws Exception {
        ApiOperationLogProvider provider = Guice.createInjector(new GuiceLogsModule())
                .getInstance(ApiOperationLogProvider.class);
        Logger logger = (Logger) LogManager.getLogger("io.ddd4j.data.logs.DefaultApiOperationLogProvider");
        Level previous = logger.getLevel();
        List<LogEvent> events = new ArrayList<>();
        AbstractAppender appender = new AbstractAppender(
                "three-line-logs", null, PatternLayout.createDefaultLayout(), false, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                events.add(event.toImmutable());
            }
        };
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
        try {
            Method method = Endpoint.class.getMethod("handle", String.class);
            MethodSignature signature = (MethodSignature) Proxy.newProxyInstance(
                    MethodSignature.class.getClassLoader(), new Class<?>[]{MethodSignature.class},
                    (proxy, invoked, arguments) -> {
                        if ("getMethod".equals(invoked.getName())) {
                            return method;
                        }
                        if ("getName".equals(invoked.getName())) {
                            return "handle";
                        }
                        throw new IllegalStateException("Unexpected signature call: " + invoked.getName());
                    });
            JoinPoint point = (JoinPoint) Proxy.newProxyInstance(
                    JoinPoint.class.getClassLoader(), new Class<?>[]{JoinPoint.class},
                    (proxy, invoked, arguments) -> {
                        if ("getSignature".equals(invoked.getName())) {
                            return signature;
                        }
                        if ("getArgs".equals(invoked.getName())) {
                            return new Object[]{"parity-input"};
                        }
                        throw new IllegalStateException("Unexpected join point call: " + invoked.getName());
                    });
            Operation operation = method.getAnnotation(Operation.class);
            provider.afterReturing(point, operation, "ok", Stopwatch.createStarted());
            assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.INFO
                            && Objects.nonNull(event.getMarker())
                            && Constants.ACCESS_MARKER.equals(event.getMarker().getName())
                            && event.getMessage().getFormattedMessage().contains("Success")),
                    "successful callback must log");
            events.clear();
            provider.afterThrowing(point, operation, new IllegalStateException("parity-failure"), Stopwatch.createStarted());
            assertTrue(events.stream().anyMatch(event -> event.getLevel() == Level.ERROR
                            && event.getMessage().getFormattedMessage().contains("parity-failure")),
                    "failure callback must log");
        } finally {
            logger.removeAppender(appender);
            logger.setLevel(previous);
            appender.stop();
        }
    }

    /** \u63d0\u4f9b <code>handle()</code> \u7b49\u4f9b\u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u72ec\u7acb\u64cd\u4f5c\u3002 */
    public static class Endpoint {
        /**
         * \u8bfb\u53d6 <code>value</code> \u4f9b\u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u3002
         * @param value \u5f53\u524d\u7528\u4f8b\u4f20\u5165\u7684\u503c
         * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>value</code>
         */
        @Operation(summary = "parity")
        public String handle(String value) {
            return value;
        }
    }
}
