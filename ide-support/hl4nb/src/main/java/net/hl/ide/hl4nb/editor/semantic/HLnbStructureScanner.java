package net.hl.ide.hl4nb.editor.semantic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.csl.api.ElementKind;
import org.netbeans.modules.csl.api.OffsetRange;
import org.netbeans.modules.csl.api.StructureItem;
import org.netbeans.modules.csl.api.StructureScanner;
import org.netbeans.modules.csl.spi.ParserResult;
import net.hl.ide.hl4nb.editor.parser.HLnbParserResult;
import org.openide.filesystems.FileObject;

/**
 * Produces the Navigator/Outline tree (classes, methods, fields) and basic
 * folding regions from the tolerant lexical scanner.
 */
public class HLnbStructureScanner implements StructureScanner {

    private static final Logger LOG = Logger.getLogger(HLnbStructureScanner.class.getName());

    @Override
    public List<? extends StructureItem> scan(ParserResult info) {
        if (!(info instanceof HLnbParserResult)) {
            return Collections.emptyList();
        }
        HLnbParserResult result = (HLnbParserResult) info;
        FileObject fileObject = result.snapshot() == null ? null
                : result.snapshot().getSource().getFileObject();
        return scanText(result.getSourceText(), fileObject);
    }

    List<? extends StructureItem> scanText(String text, FileObject fileObject) {
        try {
            HLnbSymbolScanner.ScanResult scan = HLnbSymbolScanner.scan(text);

            List<HLnbSymbolScanner.TypeDecl> types = scan.types;
            Map<HLnbSymbolScanner.TypeDecl, HLnbSymbolScanner.TypeDecl> parents = new LinkedHashMap<>();
            for (HLnbSymbolScanner.TypeDecl type : types) {
                HLnbSymbolScanner.TypeDecl parent = null;
                for (HLnbSymbolScanner.TypeDecl candidate : types) {
                    if (candidate == type) {
                        continue;
                    }
                    if (candidate.start <= type.start && candidate.end >= type.end
                            && (parent == null || (candidate.end - candidate.start)
                                    < (parent.end - parent.start))) {
                        parent = candidate;
                    }
                }
                parents.put(type, parent);
            }

            Map<HLnbSymbolScanner.TypeDecl, List<StructureItem>> typeChildren = new LinkedHashMap<>();
            List<StructureItem> roots = new ArrayList<>();
            for (HLnbSymbolScanner.TypeDecl type : types) {
                List<StructureItem> children = new ArrayList<>();
                for (HLnbSymbolScanner.Symbol member : type.members) {
                    if (member.kind == HLnbSymbolScanner.SymbolKind.CONSTRUCTOR
                            || member.kind == HLnbSymbolScanner.SymbolKind.METHOD
                            || member.kind == HLnbSymbolScanner.SymbolKind.FIELD) {
                        children.add(toItem(member, fileObject, Collections.emptyList()));
                    }
                }
                typeChildren.put(type, children);
            }
            for (HLnbSymbolScanner.TypeDecl type : types) {
                HLnbSymbolScanner.TypeDecl parent = parents.get(type);
                List<StructureItem> children = new ArrayList<>(typeChildren.get(type));
                for (HLnbSymbolScanner.TypeDecl candidate : types) {
                    if (parents.get(candidate) == type) {
                        children.add(toTypeItem(candidate, fileObject, typeChildren.get(candidate)));
                    }
                }
                if (parent == null) {
                    roots.add(toTypeItem(type, fileObject, children));
                }
            }
            // Top-level functions/fields not owned by a type
            for (HLnbSymbolScanner.Symbol symbol : scan.symbols) {
                if (symbol.ownerType != null || symbol.kind == HLnbSymbolScanner.SymbolKind.LOCAL
                        || symbol.kind == HLnbSymbolScanner.SymbolKind.PARAM
                        || symbol.kind == HLnbSymbolScanner.SymbolKind.TYPE) {
                    continue;
                }
                if (symbol.kind == HLnbSymbolScanner.SymbolKind.METHOD
                        || symbol.kind == HLnbSymbolScanner.SymbolKind.FIELD
                        || symbol.kind == HLnbSymbolScanner.SymbolKind.CONSTRUCTOR) {
                    boolean insideType = false;
                    for (HLnbSymbolScanner.TypeDecl type : types) {
                        if (symbol.start >= type.start && symbol.end <= type.end) {
                            insideType = true;
                            break;
                        }
                    }
                    if (!insideType) {
                        roots.add(toItem(symbol, fileObject, Collections.emptyList()));
                    }
                }
            }
            roots.sort((a, b) -> Long.compare(a.getPosition(), b.getPosition()));
            return roots;
        } catch (Throwable ex) {
            LOG.log(Level.FINE, "Structure scan failed", ex);
            return Collections.emptyList();
        }
    }

    private static StructureItem toTypeItem(HLnbSymbolScanner.TypeDecl type, FileObject fileObject,
            List<StructureItem> children) {
        ElementKind kind = "interface".equals(type.kind) ? ElementKind.INTERFACE : ElementKind.CLASS;
        HLnbElementHandle handle = new HLnbElementHandle(type.name, null, kind, fileObject,
                new OffsetRange(Math.max(0, type.start), Math.max(type.start, type.end)),
                "type " + type.kind + " " + type.name);
        return new HLnbStructureItem(type.name, kind, type.start, type.end, children, handle);
    }

    private static StructureItem toItem(HLnbSymbolScanner.Symbol symbol, FileObject fileObject,
            List<StructureItem> children) {
        ElementKind kind;
        String doc;
        switch (symbol.kind) {
            case CONSTRUCTOR:
                kind = ElementKind.CONSTRUCTOR;
                doc = "constructor " + symbol.name + "(" + formatParams(symbol) + ")";
                break;
            case METHOD:
                kind = ElementKind.METHOD;
                doc = "fun " + symbol.name + "(" + formatParams(symbol) + ")"
                        + (symbol.returnType == null || symbol.returnType.isEmpty()
                                ? "" : " : " + symbol.returnType);
                break;
            default:
                kind = ElementKind.FIELD;
                doc = (symbol.typeName == null || symbol.typeName.isEmpty()
                        ? "" : symbol.typeName + " ") + symbol.name;
                break;
        }
        HLnbElementHandle handle = new HLnbElementHandle(symbol.name, null, kind, fileObject,
                new OffsetRange(Math.max(0, symbol.start), Math.max(symbol.start, symbol.end)), doc);
        return new HLnbStructureItem(symbol.name, kind, symbol.start, symbol.end, children, handle);
    }

    private static String formatParams(HLnbSymbolScanner.Symbol symbol) {
        StringBuilder sb = new StringBuilder();
        for (HLnbSymbolScanner.Param p : symbol.params) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            if (p.typeName != null && !p.typeName.isEmpty()) {
                sb.append(p.typeName).append(' ');
            }
            sb.append(p.name);
        }
        return sb.toString();
    }

    @Override
    public Map<String, List<OffsetRange>> folds(ParserResult info) {
        if (!(info instanceof HLnbParserResult)) {
            return Collections.emptyMap();
        }
        return foldsText(((HLnbParserResult) info).getSourceText());
    }

    Map<String, List<OffsetRange>> foldsText(String text) {
        try {
            HLnbSymbolScanner.ScanResult scan = HLnbSymbolScanner.scan(text);
            List<OffsetRange> ranges = new ArrayList<>();
            for (HLnbSymbolScanner.TypeDecl type : scan.types) {
                if (type.end - type.start > 1) {
                    ranges.add(new OffsetRange(type.start, type.end));
                }
            }
            for (HLnbSymbolScanner.Symbol symbol : scan.symbols) {
                if ((symbol.kind == HLnbSymbolScanner.SymbolKind.METHOD
                        || symbol.kind == HLnbSymbolScanner.SymbolKind.CONSTRUCTOR)
                        && symbol.end - symbol.start > 1) {
                    ranges.add(new OffsetRange(symbol.start, symbol.end));
                }
            }
            if (ranges.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<String, List<OffsetRange>> folds = new LinkedHashMap<>();
            folds.put("codeblocks", ranges);
            return folds;
        } catch (Throwable ex) {
            return Collections.emptyMap();
        }
    }

    @Override
    public Configuration getConfiguration() {
        return new Configuration(false, true, 1);
    }
}
