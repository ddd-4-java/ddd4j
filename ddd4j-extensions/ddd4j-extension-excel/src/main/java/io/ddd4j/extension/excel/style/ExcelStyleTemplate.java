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
package io.ddd4j.extension.excel.style;

import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;

/**
 * Excel 预设样式模板。
 *
 * <p>每个枚举值封装一组样式预设（{@link #headerColor()} 表头底色、
 * {@link #contentAlign()} 内容对齐、{@link #zebraRow()} 是否斑马线），
 * 由 {@link DefaultCellStyleStrategy} 读取后翻译为 easyexcel 样式对象。
 *
 * <p>新增模板只需追加枚举值并填写预设即可。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public enum ExcelStyleTemplate {

    /**
     * 默认：浅灰表头、居中、细边框。
     */
    DEFAULT(IndexedColors.GREY_25_PERCENT.getIndex(), HorizontalAlignment.CENTER, false),

    /**
     * 列表型：蓝色表头、左对齐、无斑马线。
     */
    LIST(IndexedColors.PALE_BLUE.getIndex(), HorizontalAlignment.LEFT, false),

    /**
     * 财务型：深蓝表头、右对齐（适合数字列）、无斑马线。
     */
    FINANCE(IndexedColors.DARK_BLUE.getIndex(), HorizontalAlignment.RIGHT, false),

    /**
     * 简洁型：白色表头、居中、无边框。
     */
    MINIMAL(IndexedColors.WHITE.getIndex(), HorizontalAlignment.CENTER, false),

    /**
     * 斑马线：浅蓝表头、居中、偶数行浅灰背景。
     */
    ZEBRA(IndexedColors.ROYAL_BLUE.getIndex(), HorizontalAlignment.CENTER, true);

    /**
     * 表头使用的调色板颜色索引。
     */
    private final short headerColor;
    /**
     * 内容单元格的水平对齐方式。
     */
    private final HorizontalAlignment contentAlign;
    /**
     * 是否为内容区域启用交替底色。
     */
    private final boolean zebraRow;

    /**
     * 保存表头填充色、正文对齐和交替底色开关。
     *
     * @param headerColor  表头颜色索引
     * @param contentAlign 内容的水平对齐方式
     * @param zebraRow     是否为正文启用交替底色
     */
    ExcelStyleTemplate(short headerColor, HorizontalAlignment contentAlign, boolean zebraRow) {
        this.headerColor = headerColor;
        this.contentAlign = contentAlign;
        this.zebraRow = zebraRow;
    }

    /**
     * 表头底色（POI IndexedColors 索引）。
     *
     * @return 表头底色索引
     */
    public short headerColor() {
        return headerColor;
    }

    /**
     * 内容对齐方式。
     *
     * @return 内容对齐方式
     */
    public HorizontalAlignment contentAlign() {
        return contentAlign;
    }

    /**
     * 是否启用斑马线（偶数行底色）。
     *
     * @return 启用斑马线时为 true
     */
    public boolean zebraRow() {
        return zebraRow;
    }
}
