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

package io.ddd4j.auth.license;

import lombok.Data;

/**
 * 许可证配置属性。
 *
 * <p>承载证书 subject、公钥别称、密钥库密码、证书生成路径与签名算法等许可证校验所需配置项。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
// @ConfigurationProperties(prefix = LicenseProperties.PREFIX)
@Data
public class LicenseProperties {

    /**
     * 许可证配置属性前缀。
     */
    public static final String PREFIX = "license";

    /**
     * 证书subject
     */
    private String subject;

    /**
     * 公钥别称
     */
    private String publicAlias;

    /**
     * 访问公钥库的密码
     */
    private String storePass;

    /**
     * 证书生成路径
     */
    private String licensePath;

    /**
     * 密钥库存储路径
     */
    private String publicKeysStorePath;

    /**
     * 许可证签名算法；默认兼容 TrueLicense 1.33。
     */
    private String signatureAlgorithm = CustomKeyStoreParam.LEGACY_SIGNATURE_ALGORITHM;

}
