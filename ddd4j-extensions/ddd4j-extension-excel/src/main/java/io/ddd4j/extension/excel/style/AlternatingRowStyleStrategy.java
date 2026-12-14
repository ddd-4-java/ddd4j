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

import com.alibaba.excel.write.handler.CellWriteHandler;
import com.alibaba.excel.write.handler.context.CellWriteHandlerContext;
import com.alibaba.excel.write.metadata.style.WriteCellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;

import java.util.Objects;

/**
 * 斑马线（隔行变色）策略。
 *
 * <p>偶数数据行（rowIndex % 2 == 0）填充浅灰色底，奇数行保持默认。
 * 仅作用于<b>内容单元格</b>（不动表头）。
 *
 * <pre>{@code
 * EasyExcel.write(out, OrderVO.class)
 *     .registerWriteHandler(new AlternatingRowStyleStrategy())
 *     .sheet("订单").doWrite(data);
 * }</pre>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class AlternatingRowStyleStrategy implements CellWriteHandler {

    /**
     * 缓存并复用的交替底色单元格样式。
     */
    private final WriteCellStyle zebraStyle;

    /**
     * 默认斑马线颜色（IndexedColors.GREY_25_PERCENT）。
     */
    public AlternatingRowStyleStrategy() {
        this(IndexedColors.GREY_25_PERCENT.getIndex());
    }

    /**
     * 自定义斑马线颜色（POI IndexedColors 索引）。
     *
     * @param colorIndex POI 颜色索引
     */
    public AlternatingRowStyleStrategy(short colorIndex) {
        WriteCellStyle style = new WriteCellStyle();
        style.setFillForegroundColor(colorIndex);
        style.setFillPatternType(FillPatternType.SOLID_FOREGROUND);
        this.zebraStyle = style;
    }

    /**
     * 在非表头的偶数相对行给内容单元格应用交替底色。
     *
     * @param context 当前已写入的单元格及其位置
     */
    @Override
    public void afterCellDispose(CellWriteHandlerContext context) {
        // 跳过表头
        if (Boolean.TRUE.equals(context.getHead())) {
            return;
        }
        // relativeRowIndex 在内容区域从 0 开始；偶数行加底色
        int relativeRowIndex = Objects.isNull(context.getRelativeRowIndex()) ? -1 : context.getRelativeRowIndex();
        if (relativeRowIndex >= 0 && relativeRowIndex % 2 == 0) {
            WriteCellStyle.merge(zebraStyle, context.getFirstCellData().getOrCreateStyle());
        }
    }
}
