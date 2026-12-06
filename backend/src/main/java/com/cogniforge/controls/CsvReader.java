package com.cogniforge.controls;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal RFC 4180 reader: comma separated, fields may be quoted with ", and "" inside quotes is
 * one quote. Quoted fields may span lines. Blank lines are skipped. Throws on a malformed file.
 */
final class CsvReader {

    record Row(int line, List<String> cells) {}

    static final class MalformedCsvException extends RuntimeException {
        MalformedCsvException(String message) {
            super(message);
        }
    }

    private CsvReader() {}

    static List<Row> read(String text) {
        if (text.startsWith("﻿")) text = text.substring(1);
        List<Row> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean afterQuote = false;
        int line = 1;
        int rowStart = 1;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                        afterQuote = true;
                    }
                } else {
                    if (c == '\n') line++;
                    cell.append(c);
                }
            } else if (c == ',') {
                cells.add(cell.toString());
                cell.setLength(0);
                afterQuote = false;
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                endRow(rows, cells, cell, rowStart);
                cells = new ArrayList<>();
                afterQuote = false;
                line++;
                rowStart = line;
            } else if (afterQuote) {
                throw new MalformedCsvException("Line " + line + ": unexpected text after a closing quote.");
            } else if (c == '"') {
                if (!cell.isEmpty()) {
                    throw new MalformedCsvException("Line " + line + ": a quote may only start a field.");
                }
                quoted = true;
            } else {
                cell.append(c);
            }
            i++;
        }
        if (quoted) {
            throw new MalformedCsvException("Line " + rowStart + ": a quoted field is not closed.");
        }
        endRow(rows, cells, cell, rowStart);
        return rows;
    }

    private static void endRow(List<Row> rows, List<String> cells, StringBuilder cell, int line) {
        cells.add(cell.toString());
        cell.setLength(0);
        boolean blank = cells.size() == 1 && cells.get(0).isBlank();
        if (!blank) rows.add(new Row(line, List.copyOf(cells)));
    }
}
