/**
 * file: src/main/java/com/logtool/ui/CliInterface.java
 * 说明：Linux下的命令行交互界面
 */
package com.logtool.ui;

import com.logtool.core.ArchiveHelper;
import com.logtool.core.LogProcessor;
import com.logtool.core.LogProcessor.Mode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Scanner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CliInterface {
    private final Logger logger = LoggerFactory.getLogger(CliInterface.class);
    private final Scanner scanner = new Scanner(System.in);
    private LogProcessor processor = new LogProcessor();

    public void start() {
        try {
            System.out.println("=== Log Extractor CLI ===");
            System.out.print("请输入文件或压缩包路径: ");
            String path = scanner.nextLine().trim();
            File file = new File(path);

            if (!file.exists()) {
                System.out.println("文件不存在!");
                return;
            }

            // 1. 列出文件供选择
            List<ArchiveHelper.FileNode> nodes = ArchiveHelper.listContents(file);
            System.out.println("发现以下文件:");
            for (int i = 0; i < nodes.size(); i++) {
                ArchiveHelper.FileNode node = nodes.get(i);
                if (node.isDirectory) {
                    System.out.printf("[%d] %s/%n", i, node.name);
                } else {
                    // 计算文件大小和行数
                    String size = formatFileSize(node);
                    long lineCount = countLines(node);
                    if (lineCount >= 0) {
                        System.out.printf("[%d] %s [%s, %d 行]%n", i, node.name, size, lineCount);
                    } else {
                        System.out.printf("[%d] %s [%s]%n", i, node.name, size);
                    }
                }
            }

            System.out.print("请输入序号选择文件: ");
            int idx = Integer.parseInt(scanner.nextLine().trim());
            ArchiveHelper.FileNode selectedNode = nodes.get(idx);

            if (selectedNode.isDirectory) {
                System.out.println("暂不支持在命令行模式下进入子目录，请直接指定文件");
                return;
            }

            // 2. 选择模式
            System.out.println("选择模式: [1]时间模式 [2]行数模式 [3]关键词模式");
            String modeChoice = scanner.nextLine().trim();

            String outputName = "output.log";

            switch (modeChoice) {
                case "1": // Time
                    // --- 自动识别时间格式 + 默认时间范围 ---
                    String fmt = null;
                    List<String> previewLines = new ArrayList<>();
                    try (InputStream isPreview = ArchiveHelper.getInputStream(selectedNode);
                         BufferedReader br = new BufferedReader(new InputStreamReader(isPreview))) {
                        System.out.println("==== 日志前3行预览 ====");
                        for (int i = 0; i < 3; i++) {
                            String l = br.readLine();
                            if (l == null) break;
                            previewLines.add(l);
                            System.out.println(l);
                        }
                        System.out.println("======================");

                        fmt = detectDateFormat(previewLines);
                    } catch (Exception ex) {
                        logger.error("预览/识别时间格式失败", ex);
                    }

                    if (fmt != null) {
                        System.out.println("自动识别到的日期格式: " + fmt);
                    } else {
                        System.out.println("未能自动识别时间格式，请输入日期格式 (如 yyyy-MM-dd HH:mm:ss)，直接回车则使用默认: yyyy-MM-dd HH:mm:ss");
                        String inputFmt = scanner.nextLine().trim();
                        fmt = inputFmt.isEmpty() ? "yyyy-MM-dd HH:mm:ss" : inputFmt;
                    }

                    // 计算日志中的时间范围，作为默认开始/结束时间
                    String defaultStartStr = null;
                    String defaultEndStr = null;
                    try {
                        Date[] range = detectLogTimeRange(fmt, selectedNode);
                        if (range != null && range[0] != null) {
                            SimpleDateFormat sdf = new SimpleDateFormat(fmt);
                            defaultStartStr = sdf.format(range[0]);
                            defaultEndStr = (range[1] != null) ? sdf.format(range[1]) : defaultStartStr;
                            System.out.println("检测到日志时间范围: " + defaultStartStr + "  ~  " + defaultEndStr);
                        }
                    } catch (Exception ex) {
                        logger.error("检测日志时间范围失败", ex);
                    }

                    // 交互式获取开始/结束时间，允许直接回车使用默认
                    String startT;
                    String endT;

                    if (defaultStartStr != null && defaultEndStr != null) {
                        System.out.println("请输入开始时间，直接回车则使用默认: " + defaultStartStr);
                        String inStart = scanner.nextLine().trim();
                        startT = inStart.isEmpty() ? defaultStartStr : inStart;

                        System.out.println("请输入结束时间，直接回车则使用默认: " + defaultEndStr);
                        String inEnd = scanner.nextLine().trim();
                        endT = inEnd.isEmpty() ? defaultEndStr : inEnd;
                    } else {
                        // 没有检测到时间范围，退回原来的方式
                        System.out.println("开始时间 (" + fmt + "):");
                        startT = scanner.nextLine().trim();
                        System.out.println("结束时间 (" + fmt + "):");
                        endT = scanner.nextLine().trim();
                    }

                    outputName = selectedNode.name + "_time.log";

                    try (InputStream is = ArchiveHelper.getInputStream(selectedNode)) {
                        processor.process(is, outputName, Mode.TIME, fmt, startT, endT);
                    }
                    break;
                case "2": // Line
                    System.out.print("起始行: ");
                    String startL = scanner.nextLine();
                    System.out.print("结束行: ");
                    String endL = scanner.nextLine();
                    outputName = selectedNode.name + "_lines.log";

                    try (InputStream is = ArchiveHelper.getInputStream(selectedNode)) {
                        processor.process(is, outputName, Mode.LINE, startL, endL);
                    }
                    break;
                case "3": // Keyword
                    System.out.print("关键词: ");
                    String kw = scanner.nextLine();
                    System.out.print("上下文行数: ");
                    String ctx = scanner.nextLine();
                    outputName = selectedNode.name + "_kw.log";

                    try (InputStream is = ArchiveHelper.getInputStream(selectedNode)) {
                        processor.process(is, outputName, Mode.KEYWORD, kw, ctx);
                    }
                    break;
                default:
                    System.out.println("无效选择");
            }

            System.out.println("任务完成。输出文件: " + outputName);

        } catch (Exception e) {
            e.printStackTrace();
            logger.error("CLI Error", e);
        }
    }

    /**
     * 简单根据日志前几行内容自动识别常见的时间格式。
     * 如无法识别返回 null。
     */
    private String detectDateFormat(List<String> lines) {
        if (lines == null) return null;

        // yyyy-MM-dd HH:mm:ss 或 yyyy-MM-dd HH:mm:ss,SSS
        Pattern p1 = Pattern.compile("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(,\\d{3})?");
        // yyyy/MM/dd HH:mm:ss
        Pattern p2 = Pattern.compile("\\d{4}/\\d{2}/\\d{2} \\d{2}:\\d{2}:\\d{2}");

        for (String line : lines) {
            if (line == null) continue;
            Matcher m1 = p1.matcher(line);
            if (m1.find()) {
                String match = m1.group();
                if (match.contains(",")) {
                    return "yyyy-MM-dd HH:mm:ss,SSS";
                }
                return "yyyy-MM-dd HH:mm:ss";
            }

            Matcher m2 = p2.matcher(line);
            if (m2.find()) {
                return "yyyy/MM/dd HH:mm:ss";
            }
        }
        return null;
    }

    /**
     * 扫描整个日志，尝试根据给定的日期格式解析每一行开头的时间，返回最早和最晚的时间。
     */
    private Date[] detectLogTimeRange(String format, ArchiveHelper.FileNode node) throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat(format);
        int dateLen = format.length();
        Date earliest = null;
        Date latest = null;

        try (InputStream is = ArchiveHelper.getInputStream(node);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.length() < dateLen) continue;
                String candidate = line.substring(0, dateLen);
                try {
                    Date d = sdf.parse(candidate);
                    if (earliest == null || d.before(earliest)) {
                        earliest = d;
                    }
                    if (latest == null || d.after(latest)) {
                        latest = d;
                    }
                } catch (Exception ignore) {
                    // 这一行不是有效时间格式，跳过
                }
            }
        }

        if (earliest == null) {
            return null;
        }
        return new Date[]{earliest, latest};
    }
    
    /**
     * 格式化文件大小
     */
    private String formatFileSize(ArchiveHelper.FileNode node) {
        try {
            long size;
            if (node.parentArchive == null) {
                // 普通文件
                File f = new File(node.path);
                size = f.length();
            } else {
                // 压缩包内文件，需要读取流来获取大小
                try (InputStream is = ArchiveHelper.getInputStream(node)) {
                    size = 0;
                    byte[] buffer = new byte[8192];
                    int bytesRead;
                    while ((bytesRead = is.read(buffer)) != -1) {
                        size += bytesRead;
                    }
                }
            }
            
            if (size < 1024) {
                return size + " B";
            } else if (size < 1024 * 1024) {
                return String.format("%.1f KB", size / 1024.0);
            } else {
                return String.format("%.1f MB", size / (1024.0 * 1024.0));
            }
        } catch (Exception e) {
            logger.error("Error formatting file size", e);
            return "未知";
        }
    }
    
    /**
     * 计算文件行数（优化版：使用字节级读取，避免创建大量字符串对象）
     */
    private long countLines(ArchiveHelper.FileNode node) {
        try (InputStream is = ArchiveHelper.getInputStream(node)) {
            long count = 0;
            byte[] buffer = new byte[8192]; // 8KB 缓冲区
            int bytesRead;
            boolean hasContent = false;
            byte lastByte = 0;
            
            while ((bytesRead = is.read(buffer)) != -1) {
                hasContent = true;
                for (int i = 0; i < bytesRead; i++) {
                    if (buffer[i] == '\n') {
                        count++;
                    }
                    lastByte = buffer[i];
                }
            }
            
            // 如果文件有内容但最后不是换行符，最后一行也要计数
            if (hasContent && lastByte != '\n') {
                count++;
            }
            
            return count;
        } catch (Exception e) {
            logger.error("Error counting lines", e);
            return -1;
        }
    }
}
