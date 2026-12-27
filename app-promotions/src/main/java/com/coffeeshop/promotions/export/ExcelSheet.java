package com.coffeeshop.promotions.export;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.List;

public final class ExcelSheet {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final XSSFWorkbook workbook = new XSSFWorkbook();
    private final Sheet sheet;
    private final CellStyle titleStyle;
    private final CellStyle metaStyle;
    private final CellStyle headerStyle;
    private final CellStyle textStyle;
    private final CellStyle intStyle;
    private final CellStyle decimalStyle;
    private final CellStyle moneyStyle;
    private final CellStyle boldMoneyStyle;

    private int rowIndex;
    private int headerRowIndex = -1;
    private int columns;

    public ExcelSheet(String sheetName) {
        sheet = workbook.createSheet(sheetName);
        sheet.setDisplayGridlines(true);

        Font big = workbook.createFont();
        big.setBold(true);
        big.setFontHeightInPoints((short) 15);
        big.setColor(IndexedColors.DARK_BLUE.getIndex());

        Font metaFont = workbook.createFont();
        metaFont.setItalic(true);
        metaFont.setFontHeightInPoints((short) 10);
        metaFont.setColor(IndexedColors.GREY_50_PERCENT.getIndex());

        Font bold = workbook.createFont();
        bold.setBold(true);
        bold.setColor(IndexedColors.WHITE.getIndex());

        Font bodyBold = workbook.createFont();
        bodyBold.setBold(true);

        titleStyle = workbook.createCellStyle();
        titleStyle.setFont(big);
        titleStyle.setAlignment(HorizontalAlignment.LEFT);
        titleStyle.setVerticalAlignment(VerticalAlignment.CENTER);

        metaStyle = workbook.createCellStyle();
        metaStyle.setFont(metaFont);
        metaStyle.setAlignment(HorizontalAlignment.LEFT);
        metaStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        metaStyle.setWrapText(true);

        headerStyle = workbook.createCellStyle();
        headerStyle.setFont(bold);
        headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        headerStyle.setAlignment(HorizontalAlignment.CENTER);
        headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        headerStyle.setWrapText(true);
        applyBorders(headerStyle, BorderStyle.THIN, IndexedColors.GREY_40_PERCENT.getIndex());

        textStyle = workbook.createCellStyle();
        textStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        applyBorders(textStyle, BorderStyle.THIN, IndexedColors.GREY_25_PERCENT.getIndex());

        DataFormat format = workbook.createDataFormat();

        intStyle = workbook.createCellStyle();
        intStyle.setDataFormat(format.getFormat("#,##0"));
        intStyle.setAlignment(HorizontalAlignment.RIGHT);
        intStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        applyBorders(intStyle, BorderStyle.THIN, IndexedColors.GREY_25_PERCENT.getIndex());

        decimalStyle = workbook.createCellStyle();
        decimalStyle.setDataFormat(format.getFormat("0.0"));
        decimalStyle.setAlignment(HorizontalAlignment.RIGHT);
        decimalStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        applyBorders(decimalStyle, BorderStyle.THIN, IndexedColors.GREY_25_PERCENT.getIndex());

        moneyStyle = workbook.createCellStyle();
        moneyStyle.setDataFormat(format.getFormat("#,##0\"đ\""));
        moneyStyle.setAlignment(HorizontalAlignment.RIGHT);
        moneyStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        applyBorders(moneyStyle, BorderStyle.THIN, IndexedColors.GREY_25_PERCENT.getIndex());

        boldMoneyStyle = workbook.createCellStyle();
        boldMoneyStyle.setFont(bodyBold);
        boldMoneyStyle.setDataFormat(format.getFormat("#,##0\"đ\""));
        boldMoneyStyle.setAlignment(HorizontalAlignment.RIGHT);
        boldMoneyStyle.setVerticalAlignment(VerticalAlignment.CENTER);
        applyBorders(boldMoneyStyle, BorderStyle.THIN, IndexedColors.GREY_40_PERCENT.getIndex());
    }

    public ExcelSheet title(String text) {
        Row row = sheet.createRow(rowIndex++);
        row.setHeightInPoints(28);
        Cell cell = row.createCell(0);
        cell.setCellValue(text);
        cell.setCellStyle(titleStyle);
        return this;
    }

    public ExcelSheet line(String text) {
        Row row = sheet.createRow(rowIndex++);
        row.setHeightInPoints(20);
        Cell cell = row.createCell(0);
        cell.setCellValue(text);
        cell.setCellStyle(metaStyle);
        return this;
    }

    public ExcelSheet header(String... names) {
        if (rowIndex > 0) {
            rowIndex++;
        }
        columns = names.length;
        headerRowIndex = rowIndex;
        Row row = sheet.createRow(rowIndex++);
        row.setHeightInPoints(30);
        for (int i = 0; i < names.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(names[i]);
            cell.setCellStyle(headerStyle);
        }
        sheet.createFreezePane(0, rowIndex);
        return this;
    }

    public ExcelSheet row(Object... values) {
        write(sheet.createRow(rowIndex++), values, false);
        return this;
    }

    public ExcelSheet rows(List<Object[]> rows) {
        rows.forEach(this::row);
        return this;
    }

    public ExcelSheet mergeTitle() {
        if (columns > 1) {
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, columns - 1));
            for (int r = 1; r < headerRowIndex; r++) {
                Row row = sheet.getRow(r);
                if (row != null && row.getCell(0) != null && !row.getCell(0).getStringCellValue().isBlank()) {
                    sheet.addMergedRegion(new CellRangeAddress(r, r, 0, columns - 1));
                }
            }
            if (headerRowIndex >= 0 && rowIndex > headerRowIndex + 1) {
                sheet.setAutoFilter(new CellRangeAddress(headerRowIndex, rowIndex - 1, 0, columns - 1));
            }
        }
        return this;
    }

    public byte[] toBytes() {
        for (int i = 0; i < columns; i++) {
            sheet.autoSizeColumn(i);
            int current = sheet.getColumnWidth(i);
            int padded = (int) (current * 1.2) + 800;
            sheet.setColumnWidth(i, Math.min(Math.max(padded, 3400), 56 * 256));
        }
        try (workbook; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public ResponseEntity<byte[]> download(String fileName) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(fileName + ".xlsx", StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(toBytes());
    }

    private void write(Row row, Object[] values, boolean bold) {
        row.setHeightInPoints(22);
        for (int i = 0; i < columns; i++) {
            Cell cell = row.createCell(i);
            Object value = i < values.length ? values[i] : null;
            if (value == null) {
                cell.setCellStyle(textStyle);
                continue;
            }
            if (value instanceof BigDecimal) {
                cell.setCellValue(((BigDecimal) value).doubleValue());
                cell.setCellStyle(bold ? boldMoneyStyle : moneyStyle);
            } else if (value instanceof Long || value instanceof Integer) {
                cell.setCellValue(((Number) value).longValue());
                cell.setCellStyle(intStyle);
            } else if (value instanceof Double || value instanceof Float) {
                cell.setCellValue(((Number) value).doubleValue());
                cell.setCellStyle(decimalStyle);
            } else if (value instanceof LocalDateTime) {
                cell.setCellValue(DATE_TIME.format((LocalDateTime) value));
                cell.setCellStyle(textStyle);
            } else if (value instanceof LocalDate) {
                cell.setCellValue(DATE.format((LocalDate) value));
                cell.setCellStyle(textStyle);
            } else if (value instanceof TemporalAccessor) {
                cell.setCellValue(value.toString());
                cell.setCellStyle(textStyle);
            } else {
                cell.setCellValue(value.toString());
                cell.setCellStyle(textStyle);
            }

        }
    }

    private void applyBorders(CellStyle style, BorderStyle borderStyle, short colorIndex) {
        style.setBorderTop(borderStyle);
        style.setBorderBottom(borderStyle);
        style.setBorderLeft(borderStyle);
        style.setBorderRight(borderStyle);
        style.setTopBorderColor(colorIndex);
        style.setBottomBorderColor(colorIndex);
        style.setLeftBorderColor(colorIndex);
        style.setRightBorderColor(colorIndex);
    }
}
