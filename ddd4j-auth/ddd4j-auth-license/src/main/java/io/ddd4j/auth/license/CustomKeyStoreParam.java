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

import org.springframework.util.StringUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * 自定义KeyStoreParam，用于将公私钥存储文件存放到其他磁盘位置而不是项目中。现场使用的时候公钥大部分都不会放在项目中的
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class CustomKeyStoreParam {

    /**
     * 与已有许可证兼容的默认签名算法。
     */
    public static final String LEGACY_SIGNATURE_ALGORITHM = "SHA1withDSA";

    /**
     * 公钥/私钥在磁盘上的存储路径
     */
    private final String storePath;
    /**
     * 从密钥库中选择证书或密钥条目的别名。
     */
    private final String alias;
    /**
     * 打开密钥库所需的存储口令。
     */
    private final String storePwd;
    /**
     * 解锁密钥库中签名私钥条目的口令。
     */
    private final String keyPwd;
    /**
     * 用于签发或验证许可证的签名算法。
     */
    private final String signatureAlgorithm;

    /**
     * 使用兼容签名算法创建密钥库参数。
     *
     * @param clazz    调用方类型
     * @param resource 密钥库文件路径
     * @param alias    密钥别名
     * @param storePwd 密钥库密码
     * @param keyPwd   私钥密码，可为空
     */
    public CustomKeyStoreParam(Class<?> clazz, String resource, String alias, String storePwd, String keyPwd) {
        this(clazz, resource, alias, storePwd, keyPwd, LEGACY_SIGNATURE_ALGORITHM);
    }

    /**
     * 使用指定签名算法创建密钥库参数。
     *
     * @param clazz              调用方类型
     * @param resource           密钥库文件路径
     * @param alias              密钥别名
     * @param storePwd           密钥库密码
     * @param keyPwd             私钥密码，可为空
     * @param signatureAlgorithm 签名算法
     */
    public CustomKeyStoreParam(Class<?> clazz, String resource, String alias, String storePwd, String keyPwd,
                               String signatureAlgorithm) {
        Objects.requireNonNull(clazz, "clazz");
        this.storePath = Objects.requireNonNull(resource, "resource");
        this.alias = Objects.requireNonNull(alias, "alias");
        this.storePwd = Objects.requireNonNull(storePwd, "storePwd");
        this.keyPwd = keyPwd;
        if (!StringUtils.hasText(signatureAlgorithm)) {
            throw new IllegalArgumentException("signatureAlgorithm must not be blank");
        }
        this.signatureAlgorithm = signatureAlgorithm;
    }


    /**
     * 获取密钥别名。
     *
     * @return 密钥别名
     */
    public String getAlias() {
        return alias;
    }

    /**
     * 获取密钥库密码。
     *
     * @return 密钥库密码
     */
    public String getStorePwd() {
        return storePwd;
    }

    /**
     * 获取私钥密码。
     *
     * @return 私钥密码，可为空
     */
    public String getKeyPwd() {
        return keyPwd;
    }

    /**
     * 获取签名算法。
     *
     * @return 签名算法
     */
    public String getSignatureAlgorithm() {
        return signatureAlgorithm;
    }

    /**
     * AbstractKeyStoreParam里面的getStream()方法默认文件是存储的项目中。
     * 用于将公私钥存储文件存放到其他磁盘位置而不是项目中。
     *
     * @return 密钥库输入流
     * @throws IOException 密钥库文件无法读取时
     */
    public InputStream getStream() throws IOException {
        return new FileInputStream(new File(storePath));
    }

}
