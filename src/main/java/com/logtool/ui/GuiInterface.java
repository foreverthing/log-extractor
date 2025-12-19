
/**
 * file: src/main/java/com/logtool/ui/GuiInterface.java
 * 说明：Windows下的Swing界面
 */
package com.logtool.ui;

import com.logtool.core.ArchiveHelper;
import com.logtool.core.LogProcessor;
import com.logtool.core.LogProcessor.Mode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.DefaultTreeCellRenderer;
import java.awt.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GuiInterface {
    private final Logger logger = LoggerFactory.getLogger(GuiInterface.class);
    private JFrame frame;
    private JTree fileTree;
    private ArchiveHelper.FileNode selectedNode;
    private LogProcessor processor = new LogProcessor();
    // 缓存文件大小和行数信息
    private final Map<String, FileInfo> fileInfoCache = new HashMap<>();
    
    private static class FileInfo {
        String size;
        long lineCount;
        
        FileInfo(String size, long lineCount) {
            this.size = size;
            this.lineCount = lineCount;
        }
    }

    public void start() {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            initWindow();
        });
    }

    private void initWindow() {
        frame = new JFrame("Log Tool - 日志摘取（design by Scofield-qingluWang）");
        frame.setSize(800, 600);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());

        // 顶部操作栏
        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        JButton openBtn = new JButton("选择文件/压缩包");
        topPanel.add(openBtn);
        frame.add(topPanel, BorderLayout.NORTH);

        // 中间文件树
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("请选择文件...");
        fileTree = new JTree(root);
        // 设置自定义渲染器显示文件大小和行数
        fileTree.setCellRenderer(new FileTreeCellRenderer());
        JScrollPane treeScroll = new JScrollPane(fileTree);
        frame.add(treeScroll, BorderLayout.CENTER);

        // 底部功能区
        JPanel bottomPanel = new JPanel(new FlowLayout());
        JButton timeModeBtn = new JButton("时间摘取");
        JButton lineModeBtn = new JButton("行数摘取");
        JButton keyModeBtn = new JButton("关键字摘取");
        bottomPanel.add(lineModeBtn);
        bottomPanel.add(timeModeBtn);
        bottomPanel.add(keyModeBtn);
        frame.add(bottomPanel, BorderLayout.SOUTH);

        // 事件监听
        openBtn.addActionListener(e -> chooseFile(root));

        fileTree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
            if (node != null && node.getUserObject() instanceof ArchiveHelper.FileNode) {
                selectedNode = (ArchiveHelper.FileNode) node.getUserObject();
            }
        });

        timeModeBtn.addActionListener(e -> executeTimeMode());
        lineModeBtn.addActionListener(e -> executeLineMode());
        keyModeBtn.addActionListener(e -> executeKeywordMode());

        frame.setVisible(true);
    }

    private void chooseFile(DefaultMutableTreeNode root) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        // 设置文件选择对话框的大小
        chooser.setPreferredSize(new Dimension(1000, 700));
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            File file = chooser.getSelectedFile();
            loadFilesToTree(file, root);
        }
    }

    private void loadFilesToTree(File file, DefaultMutableTreeNode root) {
        root.removeAllChildren();
        root.setUserObject(file.getName());
        fileInfoCache.clear(); // 清空缓存
        try {
            List<ArchiveHelper.FileNode> nodes = ArchiveHelper.listContents(file);
            for (ArchiveHelper.FileNode n : nodes) {
                // 如果是目录，简易处理，实际应递归。这里只展示一层
                DefaultMutableTreeNode treeNode = new DefaultMutableTreeNode(n);
                root.add(treeNode);
                
                // 异步计算文件大小和行数（仅对文件，不对目录）
                if (!n.isDirectory) {
                    String cacheKey = n.path;
                    fileInfoCache.put(cacheKey, new FileInfo("计算中...", -1));
                    calculateFileInfoAsync(n, cacheKey);
                }
            }
            ((DefaultTreeModel)fileTree.getModel()).reload();
        } catch (Exception e) {
            JOptionPane.showMessageDialog(frame, "读取文件列表失败: " + e.getMessage());
            logger.error("Error listing files", e);
        }
    }
    
    /**
     * 异步计算文件大小和行数
     */
    private void calculateFileInfoAsync(ArchiveHelper.FileNode node, String cacheKey) {
        CompletableFuture.runAsync(() -> {
            try {
                String size = formatFileSize(node);
                long lineCount = countLines(node);
                fileInfoCache.put(cacheKey, new FileInfo(size, lineCount));
                // 更新UI
                SwingUtilities.invokeLater(() -> {
                    ((DefaultTreeModel)fileTree.getModel()).reload();
                });
            } catch (Exception e) {
                logger.error("Error calculating file info for " + node.name, e);
                fileInfoCache.put(cacheKey, new FileInfo("错误", -1));
                SwingUtilities.invokeLater(() -> {
                    ((DefaultTreeModel)fileTree.getModel()).reload();
                });
            }
        });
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

    private void executeLineMode() {
        if (validateSelection()) return;

        // 简单弹窗获取参数
        String start = JOptionPane.showInputDialog("起始行号:");
        String end = JOptionPane.showInputDialog("结束行号:");
        if (start == null || end == null) return;

        runAsync(() -> {
            String outName = generateFileName("line", start + "_" + end);
            processor.process(
                    ArchiveHelper.getInputStream(selectedNode),
                    outName,
                    Mode.LINE, start, end
            );
            return outName;
        });
    }

    private void executeKeywordMode() {
        if (validateSelection()) return;

        String keyword = JOptionPane.showInputDialog("关键字 (e.g., ERROR):");
        String context = JOptionPane.showInputDialog("保留上下文行数 (e.g., 5):", "1");
        if (keyword == null) return;

        runAsync(() -> {
            String outName = generateFileName("keyword", keyword);
            processor.process(
                    ArchiveHelper.getInputStream(selectedNode),
                    outName,
                    Mode.KEYWORD, keyword, context
            );
            return outName;
        });
    }

    private void executeTimeMode() {
        if (validateSelection()) return;

        // 1. 先读取前几行，自动识别常见的时间格式
        String detectedFormat = null;
        List<String> previewLines = new ArrayList<>();
        try (InputStream is = ArchiveHelper.getInputStream(selectedNode);
             BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder preview = new StringBuilder("前3行预览:\n");
            for (int i = 0; i < 3; i++) {
                String l = br.readLine();
                if (l != null) {
                    previewLines.add(l);
                    preview.append(l).append("\n");
                }
            }
            detectedFormat = detectDateFormat(previewLines);

            if (detectedFormat == null) {
                // 未能自动识别，退回到手动输入格式
                String manualFormat = JOptionPane.showInputDialog(
                        frame,
                        preview + "\n未能自动识别时间格式，请输入日期格式 (Java pattern, e.g. yyyy-MM-dd HH:mm:ss):",
                        "yyyy-MM-dd HH:mm:ss"
                );
                if (manualFormat == null || manualFormat.isEmpty()) {
                    return;
                }
                detectedFormat = manualFormat;
            } else {
                // 告知用户识别到的格式
                JOptionPane.showMessageDialog(
                        frame,
                        preview + "\n已自动识别时间格式为: " + detectedFormat + "\n请在接下来的弹窗中选择开始与结束时间。"
                );
            }
        } catch (Exception e) {
            JOptionPane.showMessageDialog(frame, "读取预览失败: " + e.getMessage());
            return;
        }

        // 2. 计算日志中的时间范围，作为默认的开始/结束时间
        final String format = detectedFormat;
        Date defaultStartDate;
        Date defaultEndDate;
        Date[] range = null;
        try {
            range = detectLogTimeRange(format);
        } catch (Exception ex) {
            logger.error("Failed to detect log time range", ex);
        }
        if (range != null && range[0] != null) {
            defaultStartDate = range[0];
            defaultEndDate = (range[1] != null) ? range[1] : range[0];
        } else {
            // 如果日志里没有成功解析出时间，就用当前时间兜底
            defaultStartDate = new Date();
            defaultEndDate = defaultStartDate;
        }

        SimpleDateFormat sdf;
        try {
            sdf = new SimpleDateFormat(format);
        } catch (IllegalArgumentException ex) {
            JOptionPane.showMessageDialog(frame, "日期格式不合法: " + ex.getMessage());
            return;
        }

        // 使用日志时间范围作为默认值
        SpinnerDateModel startModel = new SpinnerDateModel(defaultStartDate, null, null, Calendar.MINUTE);
        SpinnerDateModel endModel = new SpinnerDateModel(defaultEndDate, null, null, Calendar.MINUTE);
        JSpinner startSpinner = new JSpinner(startModel);
        JSpinner endSpinner = new JSpinner(endModel);
        startSpinner.setEditor(new JSpinner.DateEditor(startSpinner, format));
        endSpinner.setEditor(new JSpinner.DateEditor(endSpinner, format));

        JPanel panel = new JPanel(new GridLayout(2, 2));
        panel.add(new JLabel("开始时间:"));
        panel.add(startSpinner);
        panel.add(new JLabel("结束时间:"));
        panel.add(endSpinner);

        int result = JOptionPane.showConfirmDialog(
                frame,
                panel,
                "选择时间范围",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        if (result != JOptionPane.OK_OPTION) {
            return;
        }

        Date startDate = (Date) startSpinner.getValue();
        Date endDate = (Date) endSpinner.getValue();

        String start = sdf.format(startDate);
        String end = sdf.format(endDate);

        runAsync(() -> {
            String safeStart = sanitizeForFileName(start);
            String safeEnd = sanitizeForFileName(end);
            String outName = generateFileName("time", safeStart + "_" + safeEnd);

            processor.process(
                    ArchiveHelper.getInputStream(selectedNode),
                    outName,
                    Mode.TIME, format, start, end
            );
            return outName;
        });
    }

    /**
     * 扫描整个日志，尝试根据给定的日期格式解析每一行开头的时间，返回最早和最晚的时间。
     */
    private Date[] detectLogTimeRange(String format) throws Exception {
        SimpleDateFormat sdf = new SimpleDateFormat(format);
        int dateLen = format.length();
        Date earliest = null;
        Date latest = null;

        try (InputStream is = ArchiveHelper.getInputStream(selectedNode);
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

    private boolean validateSelection() {
        if (selectedNode == null || selectedNode.isDirectory) {
            JOptionPane.showMessageDialog(frame, "请先选择一个具体文件(非目录)");
            return true;
        }
        return false;
    }

    private String generateFileName(String mode, String param) {
        String originalName = new File(selectedNode.path).getName();
        String safeParam = sanitizeForFileName(param);
        return originalName + "_" + mode + "_" + safeParam + ".log";
    }

    /**
     * 将字符串中不适合作为文件名的字符替换为下划线，主要针对 Windows 的非法字符。
     */
    private String sanitizeForFileName(String input) {
        if (input == null) return "";
        // 替换非法字符：\/:*?"<>| 和 空白字符
        return input.replaceAll("[\\\\/:*?\"<>|\\s]", "_");
    }

    private void runAsync(ProcessorTask task) {
        new Thread(() -> {
            try {
                long startTime = System.currentTimeMillis();
                String outFileName = task.run();
                long endTime = System.currentTimeMillis();
                long duration = endTime - startTime;
                
                // 获取文件的完整绝对路径
                File outFile = new File(outFileName);
                String fullPath = outFile.getAbsolutePath();
                
                // 格式化耗时显示
                String durationStr;
                if (duration < 1000) {
                    durationStr = duration + " 毫秒";
                } else if (duration < 60000) {
                    durationStr = String.format("%.2f 秒", duration / 1000.0);
                } else {
                    long minutes = duration / 60000;
                    long seconds = (duration % 60000) / 1000;
                    durationStr = minutes + " 分 " + seconds + " 秒";
                }
                
                String message = String.format(
                    "成功! 文件已保存至:\n%s\n\n处理耗时: %s",
                    fullPath,
                    durationStr
                );
                
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(frame, message, "摘取完成", JOptionPane.INFORMATION_MESSAGE));
            } catch (Exception e) {
                logger.error("Error processing", e);
                SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(frame, "失败: " + e.getMessage(), "错误", JOptionPane.ERROR_MESSAGE));
            }
        }).start();
    }

    interface ProcessorTask {
        String run() throws Exception;
    }
    
    /**
     * 自定义树节点渲染器，显示文件大小和行数
     */
    private class FileTreeCellRenderer extends DefaultTreeCellRenderer {
        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel,
                                                      boolean expanded, boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
            
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) value;
            Object userObject = node.getUserObject();
            
            if (userObject instanceof ArchiveHelper.FileNode) {
                ArchiveHelper.FileNode fileNode = (ArchiveHelper.FileNode) userObject;
                String displayText = fileNode.name;
                
                if (!fileNode.isDirectory) {
                    FileInfo info = fileInfoCache.get(fileNode.path);
                    if (info != null) {
                        if (info.lineCount >= 0) {
                            displayText = String.format("%s [%s, %d 行]", fileNode.name, info.size, info.lineCount);
                        } else if (info.size.equals("计算中...")) {
                            displayText = String.format("%s [计算中...]", fileNode.name);
                        } else {
                            displayText = String.format("%s [%s]", fileNode.name, info.size);
                        }
                    }
                } else {
                    displayText = fileNode.name + "/";
                }
                
                setText(displayText);
            }
            
            return this;
        }
    }
}