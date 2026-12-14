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
package io.ddd4j.data.logs.aspect;

import cn.hutool.core.lang.Snowflake;
import com.google.common.base.Stopwatch;
import io.ddd4j.data.logs.ApiOperationLogProvider;
import io.ddd4j.data.logs.ApiOperationLogRequestContext;
import io.ddd4j.kit.lang.StrKit;
import io.swagger.v3.oas.annotations.Operation;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.MDC;

import java.util.Objects;

/**
 * API 操作日志切面
 * <p>拦截带有 {@link Operation} 注解的方法，自动记录请求日志、性能统计和异常信息</p>
 *
 * <p>纯 AspectJ 实现，不含 Spring 注解。Bean 装配由上层框架（如 ddd4j-boot-data-logs）通过
 * {@code @Bean} 构造方法注入完成。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Aspect
@Slf4j
public class ApiOperationLogAspect {

    /**
     * 请求 ID 参数名
     */
    public static final String REQUEST_ID_KEY = "requestId";
    /**
     * 雪花算法 ID 生成器
     */
    private final Snowflake snowflake;
    /**
     * 操作日志提供者
     */
    private final ApiOperationLogProvider logProvider;

    /**
     * 构造方法装配。
     *
     * @param snowflake   雪花算法 ID 生成器
     * @param logProvider 操作日志提供者
     */
    public ApiOperationLogAspect(Snowflake snowflake, ApiOperationLogProvider logProvider) {
        this.snowflake = snowflake;
        this.logProvider = logProvider;
    }

    /**
     * 环绕通知：拦截带有 @Operation 注解的方法
     *
     * @param pjd          连接点
     * @param apiOperation API 操作注解
     * @return 方法执行结果
     * @throws Throwable 执行异常
     */
    @Around("@annotation(io.swagger.v3.oas.annotations.Operation) && @annotation(apiOperation)")
    public Object aroundMethod(ProceedingJoinPoint pjd, Operation apiOperation) throws Throwable {

        // 1、创建并启动 Stopwatch
        String requestId = this.getRequestId();
        String taskName = Objects.nonNull(apiOperation.summary()) ? apiOperation.summary() : apiOperation.description();
        Stopwatch stopWatch = Stopwatch.createStarted();

        try {

            // 2、开启日志记录
            invokeSafely(() -> logProvider.doBefore(pjd, apiOperation), "before");

            // 3、执行代理方法
            Object result = pjd.proceed();
            stop(stopWatch);
            Object returned = result;
            invokeSafely(() -> logProvider.afterReturing(pjd, apiOperation, returned, stopWatch), "returning");
            return result;
        } catch (Throwable ex) {
            log.debug("Method invoke error !", ex);
            try {
                stop(stopWatch);
                return logProvider.wrapThrowing(pjd, apiOperation, ex, stopWatch);
            } finally {
                // 5、记录异常日志
                invokeSafely(() -> logProvider.afterThrowing(pjd, apiOperation, ex, stopWatch), "throwing");
            }
        } finally {
            MDC.clear();
        }
    }

    /**
     * 仅在计时器处于运行状态时停止计时。
     *
     * @param stopwatch 当前 API 调用的计时器
     */
    private void stop(Stopwatch stopwatch) {
        if (stopwatch.isRunning()) {
            stopwatch.stop();
        }
    }

    /**
     * 执行审计日志回调并记录其运行时异常，保留原 API 结果。
     *
     * @param callback 当前阶段的日志回调
     * @param phase    用于定位日志异常的回调阶段
     */
    private void invokeSafely(Runnable callback, String phase) {
        try {
            callback.run();
        } catch (RuntimeException exception) {
            log.warn("API operation log callback failed: phase={}", phase, exception);
        }
    }

    /**
     * 获取请求 ID（优先从参数或请求头获取，否则由雪花算法生成）
     *
     * @return 请求 ID
     */
    public String getRequestId() {
        String requestId = ApiOperationLogRequestContext.current().requestId();
        if (!StrKit.hasText(requestId)) {
            requestId = snowflake.nextIdStr();
        }
        return requestId;
    }

}
