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
package io.ddd4j.guice.annotation.ddd;

import com.google.inject.Singleton;
import io.ddd4j.annotation.ddd.DDDAnnotation;
import lombok.extern.slf4j.Slf4j;

import java.util.Objects;

/**
 * 独立验证器：验证 ddd4j-runtime-guice 内聚的 DDD 注解与 Guice @Singleton 元注解融合。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public final class AnnotationFusionVerifier {

    /**
     * 限制调用方直接创建 <code>AnnotationFusionVerifier</code> 实例。
     */
    private AnnotationFusionVerifier() {
    }

    /**
     * 验证 Guice DDD 注解的元注解组合。
     *
     * @param args 命令行参数，当前未使用
     */
    public static void main(String[] args) {
        int passed = 0;
        int failed = 0;

        log.info("=== DDD 注解元注解融合验证 ===");
        passed += verify("DomainService", DomainService.class);
        passed += verify("DomainRepository", DomainRepository.class);
        passed += verify("ApplicationService", ApplicationService.class);
        passed += verify("QueryService", QueryService.class);
        passed += verify("CommandExecutor", CommandExecutor.class);
        passed += verify("DomainEntity", DomainEntity.class);
        passed += verify("DomainValueObject", DomainValueObject.class);
        passed += verify("DomainGateway", DomainGateway.class);
        passed += verify("DomainAssembler", DomainAssembler.class);
        passed += verify("DomainConverter", DomainConverter.class);

        log.info("");
        log.info("=== @DomainEvent 不下沉验证 ===");
        try {
            Class.forName("io.ddd4j.guice.annotation.ddd.DomainEvent");
            log.error("FAIL: @DomainEvent 不应在 ddd4j-runtime-guice 聚合注解中");
            failed++;
        } catch (ClassNotFoundException e) {
            log.info("PASS: @DomainEvent 不在 ddd4j-runtime-guice 聚合注解中");
            passed++;
        }

        log.info("");
        log.info("=== 业务代码使用模式验证 ===");
        java.lang.annotation.Annotation domainServiceOnBiz = BusinessDomainService.class.getAnnotation(DomainService.class);
        if (Objects.isNull(domainServiceOnBiz)) {
            log.error("FAIL: 业务类未标注 @DomainService");
            failed++;
        } else {
            DDDAnnotation ddd = DomainService.class.getAnnotation(DDDAnnotation.class);
            Singleton singleton = DomainService.class.getAnnotation(Singleton.class);
            if (Objects.nonNull(ddd) && Objects.nonNull(singleton)) {
                log.info("PASS: 业务代码 @DomainService -> 元注解链路完整（@DDDAnnotation + @Singleton 可被框架识别）");
                passed++;
            } else {
                log.error("FAIL: @DomainService 元注解缺失");
                failed++;
            }
        }

        log.info("");
        log.info("========================================");
        int total = passed + failed;
        log.info("总计: {} | 通过: {} | 失败: {}", total, passed, failed);
        log.info("========================================");

        if (failed > 0) {
            log.error("VERIFICATION FAILED");
            throw new IllegalStateException("ddd4j-runtime-guice annotation verification failed");
        } else {
            log.info("ALL PASSED! ddd4j-runtime-guice 注解收敛符合架构设计");
        }
    }

    /**
     * 验证 DDD 注解及当前框架需要的元注解。
     *
     * @param name          用于诊断的注解名称
     * @param dddAnnotation 待验证的 DDD 注解类型
     * @return 校验通过返回 1，失败返回 0
     */
    private static int verify(
            String name,
            Class<? extends java.lang.annotation.Annotation> dddAnnotation) {

        DDDAnnotation ddd = dddAnnotation.getAnnotation(DDDAnnotation.class);
        if (Objects.isNull(ddd)) {
            log.error("FAIL {}: 缺少 @DDDAnnotation", name);
            return 0;
        }
        Singleton singleton = dddAnnotation.getAnnotation(Singleton.class);
        if (Objects.isNull(singleton)) {
            log.error("FAIL {}: 缺少 @Singleton", name);
            return 0;
        }
        log.info("PASS {}: @DDDAnnotation + @Singleton", name);
        return 1;
    }

}

/**
 * 提供带领域服务注解的示例 Bean，用于验证注解整合。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@DomainService
class BusinessDomainService {
    /**
     * 返回注解融合测试使用的服务探针结果。
     *
     * @return 固定的探针文本
     */
    public String hello() {
        return "hello";
    }
}
