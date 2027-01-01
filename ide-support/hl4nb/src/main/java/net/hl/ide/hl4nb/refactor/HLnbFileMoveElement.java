package net.hl.ide.hl4nb.refactor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.hl.ide.hl4nb.HLnbDocuments;
import net.hl.lsp.HadraProjectState;
import org.netbeans.modules.refactoring.spi.SimpleRefactoringElementImplementation;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.text.PositionBounds;
import org.openide.util.Lookup;

/** Moves/renames one source file (possibly into a new package folder) and can undo it. */
public final class HLnbFileMoveElement extends SimpleRefactoringElementImplementation {

    private final FileObject originalFile;
    private final Path oldPath;
    private final Path newPath;
    private FileObject newFile;

    public HLnbFileMoveElement(FileObject originalFile, String newUri) {
        this.originalFile = originalFile;
        String oldPathString = HadraProjectState.pathOfUri(originalFile.toURI().toString());
        String newPathString = HadraProjectState.pathOfUri(newUri);
        this.oldPath = oldPathString == null ? null : Path.of(oldPathString);
        this.newPath = newPathString == null ? null : Path.of(newPathString);
    }

    @Override
    public String getText() {
        return "Move " + originalFile.getNameExt()
                + (newPath == null ? "" : " to " + newPath.getFileName());
    }

    @Override
    public String getDisplayText() {
        return getText();
    }

    @Override
    public void performChange() {
        try {
            FileObject current = originalFile;
            if (current == null || !current.isValid()) {
                current = HLnbDocuments.fileObjectForUri(originalFile.toURI().toString());
            }
            if (current == null || newPath == null) {
                return;
            }
            FileObject targetFolder = ensureFolder(newPath.getParent());
            if (targetFolder == null) {
                return;
            }
            String fileName = newPath.getFileName().toString();
            String ext = current.getExt();
            String base = fileName;
            if (ext != null && !ext.isEmpty() && fileName.toLowerCase().endsWith("." + ext.toLowerCase())) {
                base = fileName.substring(0, fileName.length() - ext.length() - 1);
            }
            newFile = FileUtil.moveFile(current, targetFolder, base);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot move " + originalFile.getNameExt() + ": " + ex.getMessage(), ex);
        }
    }

    @Override
    public void undoChange() {
        try {
            FileObject current = newFile != null && newFile.isValid()
                    ? newFile : HLnbDocuments.fileObjectForUri(originalFile.toURI().toString());
            if (current == null || oldPath == null) {
                return;
            }
            FileObject oldFolder = ensureFolder(oldPath.getParent());
            if (oldFolder == null) {
                return;
            }
            FileUtil.moveFile(current, oldFolder, oldPath.getFileName().toString());
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot undo move of " + originalFile.getNameExt() + ": " + ex.getMessage(), ex);
        }
    }

    private static FileObject ensureFolder(Path dir) throws IOException {
        if (dir == null) {
            return null;
        }
        Path existing = dir;
        List<String> missing = new ArrayList<>();
        while (existing != null && !Files.exists(existing)) {
            Path name = existing.getFileName();
            if (name == null) {
                break;
            }
            missing.add(0, name.toString());
            existing = existing.getParent();
        }
        FileObject folder = existing == null ? null : FileUtil.toFileObject(existing.toFile());
        if (folder == null) {
            return null;
        }
        for (String part : missing) {
            folder = FileUtil.createFolder(folder, part);
            if (folder == null) {
                return null;
            }
        }
        return folder;
    }

    @Override
    public Lookup getLookup() {
        return Lookup.EMPTY;
    }

    @Override
    public FileObject getParentFile() {
        return newFile != null && newFile.isValid() ? newFile : originalFile;
    }

    @Override
    public PositionBounds getPosition() {
        return null;
    }
}
