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
package io.ddd4j.extension.excel;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.format.DateTimeFormat;
import com.alibaba.excel.annotation.write.style.ColumnWidth;
import com.alibaba.excel.annotation.write.style.ContentRowHeight;
import com.alibaba.excel.annotation.write.style.HeadRowHeight;
import io.ddd4j.extension.excel.convert.LocalDateConverter;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 测试用 POJO（共享给各测试类）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@NoArgsConstructor
@HeadRowHeight(20)
@ContentRowHeight(15)
public class TestModels {

    /**
     * 构造测试数据。
     *
     * @param n 行数
     * @return UserVO 列表
     */
    public static List<UserVO> sampleUsers(int n) {
        List<UserVO> list = new ArrayList<>(n);
        for (int i = 1; i <= n; i++) {
            list.add(new UserVO((long) i, "用户" + i,
                    LocalDate.of(1990, 1, 1).plusDays(i),
                    new Date()));
        }
        return list;
    }

    /**
     * 用户导出/导入 VO（覆盖常见类型）。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserVO {
        /**
         * 用于构造和定位测试记录的主键。
         */
        @ExcelProperty("用户ID")
        @ColumnWidth(15)
        private Long id;

        /**
         * 测试对象的显示名称。
         */
        @ExcelProperty("姓名")
        @ColumnWidth(20)
        private String name;

        /**
         * 用于验证日期字段序列化或数据映射的生日样本。
         */
        @ExcelProperty(value = "生日", converter = LocalDateConverter.class)
        @ColumnWidth(20)
        private LocalDate birthday;

        /**
         * 测试持久化模型中的创建时间字段。
         */
        @ExcelProperty("创建时间")
        @DateTimeFormat("yyyy-MM-dd HH:mm:ss")
        @ColumnWidth(25)
        private Date createTime;
    }
}
