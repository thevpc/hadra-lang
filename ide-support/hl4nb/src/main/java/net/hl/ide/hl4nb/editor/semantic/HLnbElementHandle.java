package net.hl.ide.hl4nb.editor.semantic;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import org.netbeans.modules.csl.api.ElementHandle;
import org.netbeans.modules.csl.api.ElementKind;
import org.netbeans.modules.csl.api.Modifier;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.spi.ParserResult;
import org.openide.filesystems.FileObject;

/**
 * Lightweight element handle used for completion documentation and navigation
 * targets within the current file.
 */
public class HLnbElementHandle implements ElementHandle {

    private final String name;
    private final String in;
    private final ElementKind kind;
    private final FileObject fileObject;
    private final OffsetRange range;
    private final String documentation;

    public HLnbElementHandle(String name, ElementKind kind, FileObject fileObject,
            OffsetRange range, String documentation) {
        this(name, null, kind, fileObject, range, documentation);
    }

    public HLnbElementHandle(String name, String in, ElementKind kind, FileObject fileObject,
            OffsetRange range, String documentation) {
        this.name = name == null ? "" : name;
        this.in = in;
        this.kind = kind == null ? ElementKind.OTHER : kind;
        this.fileObject = fileObject;
        this.range = range == null ? OffsetRange.NONE : range;
        this.documentation = documentation == null ? "" : documentation;
    }

    public String getDocumentation() {
        return documentation;
    }

    @Override
    public FileObject getFileObject() {
        return fileObject;
    }

    @Override
    public String getMimeType() {
        return "text/x-hl";
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getIn() {
        return in;
    }

    @Override
    public ElementKind getKind() {
        return kind;
    }

    @Override
    public Set<Modifier> getModifiers() {
        return Collections.emptySet();
    }

    @Override
    public boolean signatureEquals(ElementHandle other) {
        if (other == null) {
            return false;
        }
        return kind == other.getKind() && Objects.equals(name, other.getName())
                && Objects.equals(in, other.getIn());
    }

    @Override
    public OffsetRange getOffsetRange(ParserResult result) {
        return range;
    }
}
