package net.hl.ide.hl4nb.refactor;

import java.io.File;
import org.openide.filesystems.FileObject;

/** Refactoring request shared between the NetBeans action, UI and refactoring plugin. */
public final class HLnbRefactorRequest {

    public enum Kind {
        SYMBOL,
        FILE
    }

    public final Kind kind;
    public final FileObject file;
    public final int offset;
    public final String initialName;
    private volatile String newName;

    public HLnbRefactorRequest(Kind kind, FileObject file, int offset, String initialName) {
        this.kind = kind;
        this.file = file;
        this.offset = offset;
        this.initialName = initialName == null ? "" : initialName;
    }

    public String getNewName() {
        return newName;
    }

    public void setNewName(String newName) {
        this.newName = newName;
    }

    public FileObject getFile() {
        return file;
    }

    public int getOffset() {
        return offset;
    }

    public boolean isFile() {
        return kind == Kind.FILE;
    }

    /** Normalizes a file base name entered in the rename dialog. */
    public static String normalizeName(HLnbRefactorRequest request, String raw) {
        if (raw == null) {
            return "";
        }
        String name = raw.trim();
        if (request != null && request.isFile()) {
            if (name.toLowerCase().endsWith(".hl")) {
                name = name.substring(0, name.length() - 3);
            }
            if (name.endsWith(File.separator)) {
                name = name.substring(0, name.length() - File.separator.length());
            }
        }
        return name;
    }

    /** Returns a user-facing validation problem, or null when the name is usable. */
    public static String validateNewName(HLnbRefactorRequest request, String name) {
        if (request == null) {
            return "No refactoring source";
        }
        if (name == null || name.isEmpty()) {
            return "A name is required";
        }
        if (request.isFile()) {
            if (name.contains("/") || name.contains("\\") || name.equals(".") || name.equals("..")) {
                return "'" + name + "' is not a valid file name";
            }
            if (name.equals(request.initialName)) {
                return "The name is unchanged";
            }
            return null;
        }
        if (!net.hl.lsp.HadraFormatSupport.isValidIdentifier(name)) {
            return "'" + name + "' is not a valid HadraLang identifier";
        }
        if (name.equals(request.initialName)) {
            return "The name is unchanged";
        }
        return null;
    }
}
