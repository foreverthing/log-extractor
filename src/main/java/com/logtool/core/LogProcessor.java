/**
 * file: src/main/java/com/logtool/core/LogProcessor.java
 * 说明：核心业务逻辑，处理流式读取和摘取
 */
package com.logtool.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedList;

public class LogProcessor {
    private static final Logger logger = LoggerFactory.getLogger(LogProcessor.class);

    // 模式枚举
    public enum Mode { TIME, LINE, KEYWORD }

    /**
     * 执行摘取
     * @param inputStream 输入流（来自文件或压缩包内的entry）
     * @param outputFileName 输出文件名
     * @param mode 模式
     * @param params 参数数组
     */
    public void process(InputStream inputStream, String outputFileName, Mode mode, String... params) throws IOException {
        logger.info("Starting processing: {} Mode: {}", outputFileName, mode);

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
             BufferedWriter writer = new BufferedWriter(new FileWriter(outputFileName))) {

            switch (mode) {
                case LINE:
                    processLineMode(reader, writer, params);
                    break;
                case KEYWORD:
                    processKeywordMode(reader, writer, params);
                    break;
                case TIME:
                    processTimeMode(reader, writer, params);
                    break;
            }
        }
        logger.info("Processing complete. Output file: {}", outputFileName);
    }

    private void processLineMode(BufferedReader reader, BufferedWriter writer, String[] params) throws IOException {
        long startLine = Long.parseLong(params[0]);
        long endLine = Long.parseLong(params[1]);
        long currentLine = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            currentLine++;
            if (currentLine >= startLine && currentLine <= endLine) {
                writer.write(line);
                writer.newLine();
            }
            if (currentLine > endLine) break;
        }
    }

    private void processKeywordMode(BufferedReader reader, BufferedWriter writer, String[] params) throws IOException {
        String keyword = params[0];
        int contextLines = Integer.parseInt(params[1]); // 上下几行

        LinkedList<String> buffer = new LinkedList<>();
        int linesToPrintAfter = 0;
        String line;

        while ((line = reader.readLine()) != null) {
            if (line.contains(keyword)) {
                // 打印缓冲区（上文）
                while (!buffer.isEmpty()) {
                    writer.write(buffer.pollFirst());
                    writer.newLine();
                }
                // 打印当前行
                writer.write(line);
                writer.newLine();
                // 设置需要打印的下文行数
                linesToPrintAfter = contextLines;
            } else {
                if (linesToPrintAfter > 0) {
                    writer.write(line);
                    writer.newLine();
                    linesToPrintAfter--;
                } else {
                    // 维护上文缓冲区
                    buffer.add(line);
                    if (buffer.size() > contextLines) {
                        buffer.removeFirst();
                    }
                }
            }
        }
    }

    private void processTimeMode(BufferedReader reader, BufferedWriter writer, String[] params) throws IOException {
        String dateFormat = params[0]; // 例如 yyyy-MM-dd HH:mm:ss
        String startTimeStr = params[1];
        String endTimeStr = params[2];

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(dateFormat);
        LocalDateTime startObj = LocalDateTime.parse(startTimeStr, formatter);
        LocalDateTime endObj = LocalDateTime.parse(endTimeStr, formatter);

        String line;
        boolean isExtracting = false;
        // 用于“开始时间向上最近”：在真正进入区间前，缓冲自上一个时间戳以来的所有行
        LinkedList<String> bufferSinceLastTimestamp = new LinkedList<>();

        while ((line = reader.readLine()) != null) {
            LocalDateTime lineTime = tryParseTime(line, formatter, dateFormat.length());

            if (!isExtracting) {
                // 还没进入摘取区间，先维护缓冲
                if (lineTime != null) {
                    // 遇到新的时间戳，先判断是否应当开始摘取
                    if (lineTime.isEqual(startObj) || lineTime.isAfter(startObj)) {
                        // 没有精确命中时，开始时间“向上最近”：
                        // 把从上一个时间戳（或文件开头）到当前行的整段内容一并写出
                        isExtracting = true;
                        bufferSinceLastTimestamp.add(line);
                        for (String bufLine : bufferSinceLastTimestamp) {
                            writer.write(bufLine);
                            writer.newLine();
                        }
                        bufferSinceLastTimestamp.clear();
                        continue;
                    } else {
                        // 仍然在开始时间之前，说明进入了一个新的日志片段，清空缓冲重新记录
                        bufferSinceLastTimestamp.clear();
                    }
                }
                // 记录当前行到缓冲（可能是无时间戳的堆栈等）
                bufferSinceLastTimestamp.add(line);
            } else {
                // 已经在摘取区间内
                if (lineTime != null && (lineTime.isEqual(endObj) || lineTime.isAfter(endObj))) {
                    // 结束时间“向下最近”：一旦遇到第一条 >= endObj 的日志，把这一条写进去后停止
                    writer.write(line);
                    writer.newLine();
                    break;
                } else {
                    writer.write(line);
                    writer.newLine();
                }
            }
        }
    }

    private LocalDateTime tryParseTime(String line, DateTimeFormatter formatter, int dateLen) {
        if (line.length() < dateLen) return null;
        try {
            // 假设时间在行首
            String potentialDate = line.substring(0, dateLen);
            return LocalDateTime.parse(potentialDate, formatter);
        } catch (DateTimeParseException | StringIndexOutOfBoundsException e) {
            return null; // 这一行没有时间或者格式不对，跳过时间判断，作为上一行的附庸处理
        }
    }
}

