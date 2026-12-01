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
package io.ddd4j.core.constant;

/**
 * 常用上下文对象常量名，本地线程持有
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 */
public class ContextConstants {
    /** 当前线程已进入一个独立的 Web 请求作用域。 */
    public static final String WEB_REQUEST = "ddd4j.web.request.active";

    /**
     * 上下文中保存请求参数的键。
     */
    public static final String REQUEST_PARAMS = "request-params";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u8bf7\u6c42\u4f53\u7684\u952e\u3002 */
    public static final String REQUEST_BODY = "request-body";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u79df\u6237\u6807\u8bc6\u7684\u952e\u3002 */
    public static final String TENANT_ID = "tenant-id";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u51c6\u5907\u6267\u884c\u7684 SQL\u7684\u952e\u3002 */
    public static final String PREPARING_SQL = "preparing-sql";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58SQL \u53c2\u6570\u7684\u952e\u3002 */
    public static final String SQL_PARAMS = "sql-params";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u4e0a\u6b21 SQL \u6267\u884c\u8017\u65f6\u7684\u952e\u3002 */
    public static final String LAST_SQL_SPENDS = "last-sql-spends";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u7cfb\u7edf\u6807\u8bc6\u7684\u952e\u3002 */
    public static final String SYSTEM_ID = "system-id";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u95e8\u5e97\u6807\u8bc6\u7684\u952e\u3002 */
    public static final String SHOP_ID = "shop-id";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u89d2\u8272\u7684\u952e\u3002 */
    public static final String ROLE = "role";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u8bed\u8a00\u533a\u57df\u7684\u952e\u3002 */
    public static final String LOCALE = "locale";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u7b2c\u4e09\u65b9\u4f1a\u8bdd\u7684\u952e\u3002 */
    public static final String THIRD_SESSION = "third-session";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u5f53\u524d\u4f1a\u8bdd\u7684\u952e\u3002 */
    public static final String SESSION = "session";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u5ba2\u6237\u7aef\u7c7b\u578b\u7684\u952e\u3002 */
    public static final String CLIENT_TYPE = "client-type";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u5e94\u7528\u6807\u8bc6\u7684\u952e\u3002 */
    public static final String APP_ID = "app-id";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u7528\u6237\u6807\u8bc6\u7684\u952e\u3002 */
    public static final String USER_ID = "user-id";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u6388\u6743\u51ed\u8bc1\u7684\u952e\u3002 */
    public static final String AUTHORIZATION = "Authorization";
    /** \u4e0a\u4e0b\u6587\u4e2d\u4fdd\u5b58\u9879\u76ee\u6839\u5305\u540d\u7684\u952e\u3002 */
    public static String PROJECT_PACKAGE = "project-package";
}