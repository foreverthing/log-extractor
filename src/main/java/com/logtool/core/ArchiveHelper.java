/**
 * file: src/main/java/com/logtool/core/ArchiveHelper.java
 * 说明：处理压缩包的递归读取
 */
package com.logtool.core;

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.io.IOUtils;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

public class ArchiveHelper {

    /**
     * 简单的文件节点类，用于UI显示
     */
    public static class FileNode {
        public String name;
        public boolean isDirectory;
        // 真实路径（如果是磁盘文件）或 压缩包内的Entry Name
        public String path;
        // 如果是在压缩包里，记录父级压缩包路径
        public File parentArchive;

        public FileNode(String name, boolean isDirectory, String path, File parentArchive) {
            this.name = name;
            this.isDirectory = isDirectory;
            this.path = path;
            this.parentArchive = parentArchive; // null if it is a real disk file
        }

        @Override
        public String toString() { return name + (isDirectory?"/":""); }
    }
    /**
     * 获取压缩包内的文件列表
     * 为了简化，对于嵌套压缩包，我们暂且需要解压该内部压缩包到临时区域才能遍历
     * 或者仅仅列出顶层。为了演示，我们实现处理单层压缩包，以及如果是普通文件夹的遍历
     */
    public static List<FileNode> listContents(File file) throws Exception {
        List<FileNode> nodes = new ArrayList<>();

        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if(files != null) {
                for(File f : files) {
                    nodes.add(new FileNode(f.getName(), f.isDirectory(), f.getAbsolutePath(), null));
                }
            }
        } else {
            // 尝试作为压缩包读取
            try (InputStream fi = Files.newInputStream(file.toPath());
                 InputStream bi = new BufferedInputStream(fi);
                 ArchiveInputStream ai = new ArchiveStreamFactory().createArchiveInputStream(bi)) {

                ArchiveEntry entry;
                while ((entry = ai.getNextEntry()) != null) {
                    if (!ai.canReadEntryData(entry)) continue;
                    nodes.add(new FileNode(entry.getName(), entry.isDirectory(), entry.getName(), file));
                }
            } catch (Exception e) {
                // 不是常见压缩包，可能就是个纯文本日志
                nodes.add(new FileNode(file.getName(), false, file.getAbsolutePath(), null));
            }
        }
        return nodes;
    }

    /**
     * 获取指定文件的输入流 (处理压缩包内部文件)
     */
    public static InputStream getInputStream(FileNode node) throws Exception {
        if (node.parentArchive == null) {
            // 普通磁盘文件
            return Files.newInputStream(new File(node.path).toPath());
        } else {
            // 压缩包内文件
            // 注意：这里为了获取特定entry的流，必须重新遍历流到该位置
            // 对于大文件这是低效的，但为了"不解压"是必须的代价
            FileInputStream fi = new FileInputStream(node.parentArchive);
            BufferedInputStream bi = new BufferedInputStream(fi);
            ArchiveInputStream ai = new ArchiveStreamFactory().createArchiveInputStream(bi);

            ArchiveEntry entry;
            while ((entry = ai.getNextEntry()) != null) {
                if (entry.getName().equals(node.path)) {
                    // 找到了，返回当前 ai流，注意不要关闭它，在Processor里读取完再关
                    // 但这里有个坑，Wrap it prevent closing underlying too early if needed
                    return ai;
                }
            }
            throw new FileNotFoundException("Entry not found in archive: " + node.path);
        }
    }
}

