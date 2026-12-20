package com.coffeeshop.promotions.export;

import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class WordSheet {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    private final XWPFDocument document = new XWPFDocument();
    private final DecimalFormat vnNumber;

    public WordSheet() {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.forLanguageTag("vi-VN"));
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        vnNumber = new DecimalFormat("#,##0", symbols);
    }

    public WordSheet title(String text) {
        XWPFParagraph p = document.createParagraph();
        p.setAlignment(ParagraphAlignment.CENTER);
        p.setSpacingAfter(80);
        XWPFRun run = p.createRun();
        run.setBold(true);
        run.setFontSize(17);
        run.setColor("1B365D");
        run.setText(safe(text));
        return this;
    }

    public WordSheet subtitle(String text) {
        XWPFParagraph p = document.createParagraph();
        p.setAlignment(ParagraphAlignment.CENTER);
        p.setSpacingAfter(180);
        XWPFRun run = p.createRun();
        run.setItalic(true);
        run.setColor("5A6577");
        run.setFontSize(10.5);
        run.setText(safe(text));
        return this;
    }

    public WordSheet section(String text) {
        XWPFParagraph p = document.createParagraph();
        p.setSpacingBefore(220);
        p.setSpacingAfter(100);
        XWPFRun run = p.createRun();
        run.setBold(true);
        run.setFontSize(12);
        run.setColor("1B365D");
        run.setText(safe(text));
        return this;
    }

    public WordSheet keyValueTable(List<String[]> pairs) {
        if (pairs == null || pairs.isEmpty()) {
            return this;
        }
        XWPFTable table = document.createTable(pairs.size(), 2);
        styleTable(table);
        for (int i = 0; i < pairs.size(); i++) {
            String[] pair = pairs.get(i);
            XWPFTableRow row = table.getRow(i);
            writeCell(row.getCell(0), pair.length > 0 ? pair[0] : "", true, "F2F5F9", ParagraphAlignment.LEFT);
            writeCell(row.getCell(1), pair.length > 1 ? pair[1] : "", false, i % 2 == 1 ? "FAFBFD" : null, ParagraphAlignment.RIGHT);
        }
        return this;
    }

    public WordSheet table(String[] headers, List<Object[]> rows) {
        int rowCount = 1 + (rows != null ? rows.size() : 0);
        XWPFTable table = document.createTable(rowCount, headers.length);
        styleTable(table);

        XWPFTableRow headerRow = table.getRow(0);
        for (int i = 0; i < headers.length; i++) {
            writeCell(headerRow.getCell(i), headers[i], true, "1B365D", ParagraphAlignment.CENTER);
        }

        if (rows != null) {
            for (int r = 0; r < rows.size(); r++) {
                Object[] values = rows.get(r);
                XWPFTableRow row = table.getRow(r + 1);
                String fill = (r % 2 == 1) ? "F7F9FC" : null;
                for (int c = 0; c < headers.length; c++) {
                    Object val = c < values.length ? values[c] : null;
                    boolean numeric = val instanceof Number;
                    writeCell(
                            row.getCell(c),
                            formatValue(val),
                            false,
                            fill,
                            numeric ? ParagraphAlignment.RIGHT : ParagraphAlignment.LEFT
                    );
                }
            }
        }
        return this;
    }

    /**
     * Bảng biểu đồ dạng thanh ngang (dùng ký tự block + giá trị) cho Word không phụ thuộc thư viện vẽ ngoài.
     */
    public WordSheet barChartTable(String metricLabel, List<String[]> items, List<Double> values) {
        if (items == null || items.isEmpty()) {
            return this;
        }
        double max = values.stream()
                .mapToDouble(v -> v == null ? 0.0 : Math.max(0.0, v))
                .max()
                .orElse(0.0);
        String[] headers = {"Chiến dịch", "Biểu đồ " + metricLabel, "Giá trị"};
        XWPFTable table = document.createTable(items.size() + 1, 3);
        styleTable(table);

        XWPFTableRow head = table.getRow(0);
        writeCell(head.getCell(0), headers[0], true, "2B4C7E", ParagraphAlignment.LEFT);
        writeCell(head.getCell(1), headers[1], true, "2B4C7E", ParagraphAlignment.LEFT);
        writeCell(head.getCell(2), headers[2], true, "2B4C7E", ParagraphAlignment.RIGHT);

        for (int i = 0; i < items.size(); i++) {
            double raw = i < values.size() && values.get(i) != null ? Math.max(0.0, values.get(i)) : 0.0;
            int bars = max > 0 ? (int) Math.round((raw / max) * 24.0) : 0;
            String barText = bars > 0 ? String.join("", Collections.nCopies(Math.max(1, bars), "█")) : "—";
            XWPFTableRow row = table.getRow(i + 1);
            String fill = i % 2 == 1 ? "F7F9FC" : null;
            writeCell(row.getCell(0), items.get(i)[0], true, fill, ParagraphAlignment.LEFT);
            writeCell(row.getCell(1), barText, false, fill, ParagraphAlignment.LEFT);
            writeCell(row.getCell(2), items.get(i)[1], false, fill, ParagraphAlignment.RIGHT);
        }
        return this;
    }

    public byte[] toBytes() {
        try (document; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public ResponseEntity<byte[]> download(String fileName) {
        String resolved = fileName.endsWith(".docx") ? fileName : fileName + ".docx";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(resolved, StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(DOCX_MIME))
                .body(toBytes());
    }

    private void styleTable(XWPFTable table) {
        CTTblPr tblPr = table.getCTTbl().getTblPr();
        CTTblWidth width = tblPr.isSetTblW() ? tblPr.getTblW() : tblPr.addNewTblW();
        width.setW(BigDecimal.valueOf(5000).toBigInteger());
        width.setType(STTblWidth.PCT);

        CTTblBorders borders = tblPr.isSetTblBorders() ? tblPr.getTblBorders() : tblPr.addNewTblBorders();
        setBorder(borders.addNewTop(), "CBD5E1");
        setBorder(borders.addNewBottom(), "CBD5E1");
        setBorder(borders.addNewLeft(), "CBD5E1");
        setBorder(borders.addNewRight(), "CBD5E1");
        setBorder(borders.addNewInsideH(), "E2E8F0");
        setBorder(borders.addNewInsideV(), "E2E8F0");
    }

    private void setBorder(CTBorder border, String color) {
        border.setVal(STBorder.SINGLE);
        border.setSz(BigDecimal.valueOf(4).toBigInteger());
        border.setColor(color);
    }

    private void writeCell(XWPFTableCell cell, String text, boolean bold, String fillHex, ParagraphAlignment align) {
        if (fillHex != null) {
            cell.setColor(fillHex);
        }
        CTTcPr tcPr = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
        CTVerticalJc vAlign = tcPr.isSetVAlign() ? tcPr.getVAlign() : tcPr.addNewVAlign();
        vAlign.setVal(STVerticalJc.CENTER);

        cell.removeParagraph(0);
        XWPFParagraph p = cell.addParagraph();
        p.setAlignment(align);
        p.setSpacingBefore(70);
        p.setSpacingAfter(70);
        XWPFRun run = p.createRun();
        run.setBold(bold);
        run.setFontSize(9.5);
        if ("1B365D".equals(fillHex) || "2B4C7E".equals(fillHex)) {
            run.setColor("FFFFFF");
        }
        run.setText(safe(text));
    }

    private String formatValue(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Number) {
            return vnNumber.format(value);
        }
        if (value instanceof LocalDateTime) {
            return DATE_TIME.format((LocalDateTime) value);
        }
        if (value instanceof LocalDate) {
            return DATE.format((LocalDate) value);
        }
        if (value instanceof TemporalAccessor) {
            return value.toString();
        }
        return value.toString();
    }

    private String safe(String text) {
        return text != null ? text : "";
    }
}
