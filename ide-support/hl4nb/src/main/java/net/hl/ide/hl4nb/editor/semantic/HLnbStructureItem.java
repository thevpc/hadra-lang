package net.hl.ide.hl4nb.editor.semantic;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import javax.swing.ImageIcon;
import org.netbeans.modules.csl.api.ElementHandle;
import org.netbeans.modules.csl.api.ElementKind;
import org.netbeans.modules.csl.api.HtmlFormatter;
import org.netbeans.modules.csl.api.Modifier;
import org.netbeans.modules.csl.api.StructureItem;

/**
 * Immutable navigator/outline item.
 */
class HLnbStructureItem implements StructureItem {

    private final String name;
    private final ElementKind kind;
    private final long position;
    private final long endPosition;
    private final List<StructureItem> children;
    private final ElementHandle handle;

    HLnbStructureItem(String name, ElementKind kind, long position, long endPosition,
            List<StructureItem> children, ElementHandle handle) {
        this.name = name == null ? "" : name;
        this.kind = kind == null ? ElementKind.OTHER : kind;
        this.position = position;
        this.endPosition = Math.max(position, endPosition);
        this.children = children == null ? Collections.emptyList()
                : Collections.unmodifiableList(new java.util.ArrayList<>(children));
        this.handle = handle;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getSortText() {
        return String.format("%010d", Math.max(0, position)) + ":" + name;
    }

    @Override
    public String getHtml(HtmlFormatter formatter) {
        formatter.name(kind, true);
        formatter.appendText(name);
        formatter.name(kind, false);
        return formatter.getText();
    }

    @Override
    public ElementHandle getElementHandle() {
        return handle;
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
    public boolean isLeaf() {
        return children.isEmpty();
    }

    @Override
    public List<? extends StructureItem> getNestedItems() {
        return children;
    }

    @Override
    public long getPosition() {
        return position;
    }

    @Override
    public long getEndPosition() {
        return endPosition;
    }

    @Override
    public ImageIcon getCustomIcon() {
        return null;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(name, kind, position, endPosition);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof HLnbStructureItem)) {
            return false;
        }
        HLnbStructureItem other = (HLnbStructureItem) obj;
        return position == other.position && endPosition == other.endPosition
                && kind == other.kind && name.equals(other.name);
    }
}
