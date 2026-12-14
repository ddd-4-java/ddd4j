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
package io.ddd4j.data.mybatis.repository;

import org.apache.ibatis.enhance.mapper.EnhanceMapper;

import java.io.Serializable;

/**
 * 普通业务仓储所需的原生 MyBatis Mapper。具体 Mapper 用 XML 或注解声明删除 SQL，
 * 可按业务选择逻辑删除或物理删除。
 *
 * @param <P> 持久化对象类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisCrudMapper<P> extends EnhanceMapper<P> {

    /**
     * 按主键删除记录。
     *
     * @param id 主键
     * @return 本次删除影响的行数
     */
    int deleteById(Serializable id);
}
