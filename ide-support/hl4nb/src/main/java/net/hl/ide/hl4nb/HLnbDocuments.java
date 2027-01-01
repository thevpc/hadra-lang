package net.hl.ide.hl4nb;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import net.hl.lsp.HadraProjectState;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.TextDocument;
import org.netbeans.modules.editor.NbEditorUtilities;
import org.openide.cookies.EditorCookie;
import org.openide.cookies.LineCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.URLMapper;
import org.openide.loaders.DataObject;
import org.openide.text.CloneableEditorSupport;
import org.openide.text.Line;
import org.openide.text.NbDocument;
import org.openide.text.PositionBounds;
import org.openide.text.PositionRef;
import org.openide.windows.TopComponent;
import org.openide.windows.WindowManager;

/** Bridge between NetBeans editor documents and the compiler-backed IDE model. */
public final class HLnbDocuments {

    private HLnbDocuments() {
    }

    public static boolean isHadra(FileObject file) {
        return file != null && !file.isFolder() && "hl".equalsIgnoreCase(file.getExt());
    }

    public static boolean isModuleDescriptor(FileObject file) {
        return file != null && "module.hl".equalsIgnoreCase(file.getNameExt());
    }

    /** Reads the live text of an open file, falling back to the file on disk. */
    public static TextDocument snapshot(FileObject file) throws IOException {
        if (file == null) {
            throw new IOException("no file");
        }
        String text = null;
        try {
            DataObject dataObject = DataObject.find(file);
            EditorCookie editor = dataObject == null ? null : dataObject.getLookup().lookup(EditorCookie.class);
            Document document = editor == null ? null : editor.getDocument();
            if (document != null) {
                text = document.getText(0, document.getLength());
            }
        } catch (Throwable ignored) {
            // fall back to disk
        }
        if (text == null) {
            text = file.asText("UTF-8");
        }
        return TextDocument.of(file.toURI().toString(), "hl", text);
    }

    public static TextDocument snapshotForUri(String uri) {
        FileObject file = fileObjectForUri(uri);
        if (file != null) {
            try {
                return snapshot(file);
            } catch (Throwable ignored) {
                // fall through to disk/URI
            }
        }
        String path = HadraProjectState.pathOfUri(uri);
        if (path != null) {
            try {
                Path p = Path.of(path);
                if (Files.isRegularFile(p)) {
                    return TextDocument.of(uri, "hl", Files.readString(p, StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
                // not a readable local file
            }
        }
        return null;
    }

    public static TextDocument documentForUri(String uri) {
        if (uri == null) {
            return null;
        }
        for (TextDocument d : HadraProjectState.openDocuments()) {
            if (uri.equals(d.uri())) {
                return d;
            }
        }
        return snapshotForUri(uri);
    }

    public static FileObject fileObjectForUri(String uri) {
        if (uri == null) {
            return null;
        }
        try {
            URI parsed = URI.create(uri);
            FileObject file = parsed.isAbsolute() && parsed.getScheme() != null
                    ? URLMapper.findFileObject(parsed.toURL()) : null;
            if (file != null) {
                return file;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        String path = HadraProjectState.pathOfUri(uri);
        if (path != null) {
            return FileUtil.toFileObject(new File(path));
        }
        return null;
    }

    /** All currently open .hl editor documents (live text, including unsaved modifications). */
    public static List<TextDocument> openDocuments() {
        if (!SwingUtilities.isEventDispatchThread()) {
            final List<TextDocument>[] box = new List[1];
            try {
                SwingUtilities.invokeAndWait(() -> box[0] = openDocumentsOnEdt());
            } catch (Throwable ignored) {
                return List.of();
            }
            return box[0] == null ? List.of() : box[0];
        }
        return openDocumentsOnEdt();
    }

    private static List<TextDocument> openDocumentsOnEdt() {
        Map<String, TextDocument> byUri = new LinkedHashMap<>();
        java.util.Collection<? extends TopComponent> opened;
        try {
            opened = WindowManager.getDefault().getRegistry().getOpened();
        } catch (Throwable ignored) {
            return List.of();
        }
        for (TopComponent tc : opened) {
            if (tc == null) {
                continue;
            }
            JEditorPane pane = tc.getLookup().lookup(JEditorPane.class);
            if (pane == null) {
                EditorCookie ec = tc.getLookup().lookup(EditorCookie.class);
                if (ec != null) {
                    JEditorPane[] panes = ec.getOpenedPanes();
                    if (panes != null && panes.length > 0) {
                        pane = panes[0];
                    }
                }
            }
            if (pane == null || pane.getDocument() == null) {
                continue;
            }
            Document document = pane.getDocument();
            FileObject file = fileOf(document, tc);
            if (!isHadra(file)) {
                continue;
            }
            try {
                String text = document.getText(0, document.getLength());
                TextDocument td = TextDocument.of(file.toURI().toString(), "hl", text);
                byUri.put(td.uri(), td);
            } catch (BadLocationException ignored) {
                // skip invalid document snapshot
            }
        }
        return new ArrayList<>(byUri.values());
    }

    private static FileObject fileOf(Document document, TopComponent tc) {
        try {
            FileObject file = NbEditorUtilities.getFileObject(document);
            if (file != null) {
                return file;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        if (tc != null) {
            DataObject dobj = tc.getLookup().lookup(DataObject.class);
            if (dobj != null) {
                return dobj.getPrimaryFile();
            }
            FileObject fo = tc.getLookup().lookup(FileObject.class);
            if (fo != null) {
                return fo;
            }
        }
        return null;
    }

    /** Refreshes the compiler model's live-document cache before an IDE operation. */
    public static void syncOpenDocuments() {
        syncOpenDocuments(null);
    }

    public static void syncOpenDocuments(TextDocument current) {
        Map<String, TextDocument> byUri = new LinkedHashMap<>();
        if (current != null) {
            byUri.put(current.uri(), current);
        }
        for (TextDocument d : openDocuments()) {
            byUri.putIfAbsent(d.uri(), d);
        }
        HadraProjectState.setOpenDocuments(byUri.values());
    }

    /** Resolves an offset range in a live/disk snapshot; returns {start, end}. */
    public static int[] offsets(TextDocument document, Range range) {
        if (document == null || range == null) {
            return new int[]{0, 0};
        }
        return new int[]{document.offsetAt(range.start()), document.offsetAt(range.end())};
    }

    public static void openLocation(Location location) {
        if (location == null) {
            return;
        }
        FileObject file = fileObjectForUri(location.uri());
        if (file == null) {
            return;
        }
        try {
            DataObject dataObject = DataObject.find(file);
            EditorCookie editor = dataObject == null ? null : dataObject.getLookup().lookup(EditorCookie.class);
            if (editor != null) {
                editor.open();
            }
            LineCookie lines = file.getLookup().lookup(LineCookie.class);
            if (lines != null && location.range() != null) {
                int lineIndex = Math.max(0, location.range().start().line());
                Line.Set set = lines.getLineSet();
                if (lineIndex < set.getLines().size()) {
                    Line line = set.getCurrent(lineIndex);
                    line.show(Line.ShowOpenType.OPEN, Line.ShowVisibilityType.FOCUS);
                }
            }
        } catch (Throwable ignored) {
            // keep navigation best effort
        }
    }

    /** Whether at least one .hl editor is currently open. */
    public static boolean hasOpenHadraDocument() {
        return !openDocuments().isEmpty();
    }

    /** Creates NetBeans position bounds for an LSP range in a file. */
    public static PositionBounds createBounds(FileObject file, Range range) {
        if (file == null || range == null) {
            return null;
        }
        try {
            TextDocument snapshot = snapshot(file);
            int start = snapshot.offsetAt(range.start());
            int end = snapshot.offsetAt(range.end());
            DataObject dataObject = DataObject.find(file);
            EditorCookie editor = dataObject == null ? null : dataObject.getLookup().lookup(EditorCookie.class);
            CloneableEditorSupport support = file.getLookup().lookup(CloneableEditorSupport.class);
            if (support == null) {
                return null;
            }
            if (editor != null) {
                editor.openDocument();
            }
            return new PositionBounds(
                    support.createPositionRef(start, javax.swing.text.Position.Bias.Forward),
                    support.createPositionRef(end, javax.swing.text.Position.Bias.Forward));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** A single source line with the usage range emphasized for the Find Usages panel. */
    public static String annotatedLine(FileObject file, Range range) {
        if (file == null || range == null) {
            return "";
        }
        try {
            TextDocument snapshot = snapshot(file);
            int lineIndex = range.start().line();
            if (lineIndex < 0 || lineIndex >= snapshot.lineCount()) {
                return "";
            }
            String line = snapshot.lineText(lineIndex);
            int start = Math.max(0, Math.min(range.start().character(), line.length()));
            int end = range.end().line() == lineIndex
                    ? Math.max(start, Math.min(range.end().character(), line.length())) : line.length();
            return line.substring(0, start) + "<strong>" + line.substring(start, end) + "</strong>" + line.substring(end);
        } catch (Throwable ignored) {
            return file.getNameExt();
        }
    }
}
