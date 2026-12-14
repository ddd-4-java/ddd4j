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
package io.ddd4j.extension.excel.convert;

import com.alibaba.excel.converters.Converter;
import com.alibaba.excel.enums.CellDataTypeEnum;
import com.alibaba.excel.metadata.GlobalConfiguration;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.metadata.data.WriteCellData;
import com.alibaba.excel.metadata.property.ExcelContentProperty;
import io.ddd4j.kit.lang.StrKit;

import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 通用枚举转换器（基于枚举常量名 {@code name()}）。
 *
 * <p>在 DTO 中泛型字段无法直接标注 {@code converter}，可继承本类指定具体类型：
 *
 * <pre>
 * public class OrderStatusConverter extends EnumNameConverter&lt;OrderStatus&gt; {
 *     public OrderStatusConverter() { super(OrderStatus.class); }
 * }
 *
 * {@literal @}ExcelProperty(value = "状态", converter = OrderStatusConverter.class)
 * private OrderStatus status;
 * </pre>
 *
 * <p>如需基于 label/i18n 的枚举转换，可继承后重写
 * {@link #convertToExcelDataLabel(Enum)} 与 {@link #convertFromLabel(String)}。
 *
 * @param <E> 枚举类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class EnumNameConverter<E extends Enum<E>> implements Converter<E> {

    /**
     * 单元格文本转换的目标枚举类型。
     */
    private final Class<E> enumType;
    /**
     * 按导入文本索引目标枚举常量的映射。
     */
    private final Map<String, E> nameIndex;

    /**
     * 构造枚举转换器。
     *
     * @param enumType 枚举类型（不可为 null）
     */
    protected EnumNameConverter(Class<E> enumType) {
        if (Objects.isNull(enumType)) {
            throw new IllegalArgumentException("enumType must not be null");
        }
        this.enumType = enumType;
        this.nameIndex = Arrays.stream(enumType.getEnumConstants())
                .collect(Collectors.toMap(Enum::name, Function.identity(), (a, b) -> a));
    }

    /**
     * 读取<code>enumType</code> 字段。
     *
     * @return <code>enumType</code> 字段
     */
    @Override
    public Class<?> supportJavaTypeKey() {
        return enumType;
    }

    /**
     * 声明转换器处理的 Excel 单元格类型。
     *
     * @return 字符串型单元格类型
     */
    @Override
    public CellDataTypeEnum supportExcelTypeKey() {
        return CellDataTypeEnum.STRING;
    }

    /**
     * 按标签查找枚举常量。
     *
     * @param cellData            当前读取的文本单元格
     * @param contentProperty     当前字段的 Excel 列元数据
     * @param globalConfiguration 工作簿级转换配置
     * @return 对应的枚举常量，空单元格返回空
     */
    @Override
    public E convertToJavaData(ReadCellData<?> cellData,
                               ExcelContentProperty contentProperty,
                               GlobalConfiguration globalConfiguration) {
        if (Objects.isNull(cellData) || StrKit.isEmpty(cellData.getStringValue())) {
            return null;
        }
        return convertFromLabel(cellData.getStringValue());
    }

    /**
     * 将枚举常量格式化为导出标签。
     *
     * @param value               待导出的值
     * @param contentProperty     当前字段的 Excel 列元数据
     * @param globalConfiguration 工作簿级转换配置
     * @return 字符串型写入单元格，空引用写为空文本
     */
    @Override
    public WriteCellData<?> convertToExcelData(E value,
                                               ExcelContentProperty contentProperty,
                                               GlobalConfiguration globalConfiguration) {
        if (Objects.isNull(value)) {
            return new WriteCellData<>("");
        }
        return new WriteCellData<>(convertToExcelDataLabel(value));
    }

    /**
     * 默认按枚举 {@code name()} 输出。子类可重写为 label。
     *
     * @param value 枚举值
     * @return Excel 单元格字符串
     */
    protected String convertToExcelDataLabel(E value) {
        return value.name();
    }

    /**
     * 默认按枚举 {@code name()} 解析。子类可重写为按 label 反查。
     *
     * @param label 单元格字符串
     * @return 枚举值；找不到抛 {@link IllegalArgumentException}
     */
    protected E convertFromLabel(String label) {
        E v = nameIndex.get(label);
        if (Objects.isNull(v)) {
            throw new IllegalArgumentException(
                    "Unknown enum value '" + label + "' for " + enumType.getName());
        }
        return v;
    }
}
