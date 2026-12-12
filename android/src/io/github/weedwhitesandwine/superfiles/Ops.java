package io.github.weedwhitesandwine.superfiles;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Moving, copying, renaming and deleting files and folders. Runs off the UI thread. */
final class Ops {
    private Ops() {}

    /** Files the Supernote keeps beside a document (its annotations: "book.pdf.mark"). */
    static List<File> companions(File f) {
        List<File> out = new ArrayList<>();
        if (f.isFile()) {
            File mark = new File(f.getParentFile(), f.getName() + ".mark");
            if (mark.exists()) out.add(mark);
        }
        return out;
    }

    /** "name.ext", or "name (2).ext", "name (3).ext"… if that is taken in dir. */
    static File freeName(File dir, String name, boolean folder) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        boolean ext = dot > 0 && !folder;
        String stem = ext ? name.substring(0, dot) : name, tail = ext ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            f = new File(dir, stem + " (" + i + ")" + tail);
            if (!f.exists()) return f;
        }
    }

    /** True when target is src itself or inside it (a folder can't go into itself). */
    static boolean inside(File target, File src) {
        String t = target.getAbsolutePath() + "/", s = src.getAbsolutePath() + "/";
        return t.startsWith(s);
    }

    /** Move src into dir. A rename when it can be; otherwise copy, check, then delete the original.
     *  Returns where it ended up; throws when nothing was moved (the original is then untouched). */
    static File move(File src, File dir, List<String> touched) throws IOException {
        if (inside(dir, src)) throw new IOException("can't move a folder into itself");
        if (src.getParentFile() != null && src.getParentFile().getAbsolutePath().equals(dir.getAbsolutePath())) return src;
        File to = freeName(dir, src.getName(), src.isDirectory());
        touched.add(src.getAbsolutePath());
        touched.add(to.getAbsolutePath());
        if (src.renameTo(to)) return to;
        copyAll(src, to);
        if (size(src) != size(to)) {
            deleteAll(to);
            throw new IOException("the copy of " + src.getName() + " came out different; nothing was moved");
        }
        deleteAll(src);
        return to;
    }

    /** Copy src into dir (never over anything). */
    static File copy(File src, File dir, List<String> touched) throws IOException {
        if (inside(dir, src)) throw new IOException("can't copy a folder into itself");
        File to = freeName(dir, src.getName(), src.isDirectory());
        touched.add(to.getAbsolutePath());
        copyAll(src, to);
        return to;
    }

    static File rename(File f, String name, List<String> touched) throws IOException {
        if (name.isEmpty() || name.contains("/")) throw new IOException("that name can't be used");
        File to = new File(f.getParentFile(), name);
        if (to.exists()) throw new IOException("there is already something called " + name + " here");
        if (!f.renameTo(to)) throw new IOException("the Supernote refused to rename it");
        touched.add(f.getAbsolutePath());
        touched.add(to.getAbsolutePath());
        // a document's annotations follow it
        File mark = new File(f.getParentFile(), f.getName() + ".mark");
        if (mark.exists()) mark.renameTo(new File(f.getParentFile(), name + ".mark"));
        return to;
    }

    static void deleteAll(File f) throws IOException {
        if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteAll(k);
        }
        if (f.exists() && !f.delete()) throw new IOException("couldn't delete " + f.getName());
    }

    private static void copyAll(File src, File to) throws IOException {
        if (src.isDirectory()) {
            if (!to.mkdirs() && !to.isDirectory()) throw new IOException("couldn't make " + to.getName());
            File[] kids = src.listFiles();
            if (kids == null) throw new IOException("couldn't read " + src.getName());
            for (File k : kids) copyAll(k, new File(to, k.getName()));
            to.setLastModified(src.lastModified());
            return;
        }
        File part = new File(to.getParentFile(), to.getName() + ".part");
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        } catch (IOException e) {
            part.delete();
            throw e;
        }
        if (!part.renameTo(to)) {
            part.delete();
            throw new IOException("couldn't finish " + to.getName());
        }
        to.setLastModified(src.lastModified());
    }

    /** Total bytes in a file or folder. */
    static long size(File f) {
        if (!f.isDirectory()) return f.length();
        long n = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) n += size(k);
        return n;
    }
}
