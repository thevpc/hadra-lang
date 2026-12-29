package net.hl.lsp;

import net.hl.lsp.api.ColorPresentation;
import net.hl.lsp.api.ColorValue;
import net.hl.lsp.api.CompletionItem;
import net.hl.lsp.api.CompletionItemKind;
import net.hl.lsp.api.Diagnostic;
import net.hl.lsp.api.DiagnosticSeverity;
import net.hl.lsp.api.DocumentSymbol;
import net.hl.lsp.api.Location;
import net.hl.lsp.api.Range;
import net.hl.lsp.api.SymbolKind;
import net.hl.lsp.api.TextEdit;
import net.hl.lsp.api.WorkspaceEdit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class LspConversions {

    private LspConversions() {
    }

    static org.eclipse.lsp4j.Position toLsp(net.hl.lsp.api.Position position) {
        return new org.eclipse.lsp4j.Position(position.line(), position.character());
    }

    static net.hl.lsp.api.Position fromLsp(org.eclipse.lsp4j.Position position) {
        return net.hl.lsp.api.Position.of(position.getLine(), position.getCharacter());
    }

    static org.eclipse.lsp4j.Range toLsp(Range range) {
        return new org.eclipse.lsp4j.Range(toLsp(range.start()), toLsp(range.end()));
    }

    static Range fromLsp(org.eclipse.lsp4j.Range range) {
        return new Range(fromLsp(range.getStart()), fromLsp(range.getEnd()));
    }

    static org.eclipse.lsp4j.Diagnostic toLsp(Diagnostic diagnostic) {
        org.eclipse.lsp4j.Diagnostic d = new org.eclipse.lsp4j.Diagnostic(
                toLsp(diagnostic.range()),
                diagnostic.message(),
                toLsp(diagnostic.severity()),
                diagnostic.source()
        );
        if (diagnostic.code() != null) {
            d.setCode(diagnostic.code());
        }
        return d;
    }

    private static org.eclipse.lsp4j.DiagnosticSeverity toLsp(DiagnosticSeverity severity) {
        return switch (severity) {
            case ERROR -> org.eclipse.lsp4j.DiagnosticSeverity.Error;
            case WARNING -> org.eclipse.lsp4j.DiagnosticSeverity.Warning;
            case INFORMATION -> org.eclipse.lsp4j.DiagnosticSeverity.Information;
            case HINT -> org.eclipse.lsp4j.DiagnosticSeverity.Hint;
        };
    }

    static org.eclipse.lsp4j.Hover toLsp(net.hl.lsp.api.Hover hover) {
        org.eclipse.lsp4j.MarkupContent markup = new org.eclipse.lsp4j.MarkupContent(
                "markdown", hover.contents() == null ? "" : hover.contents());
        if (hover.range() == null) {
            return new org.eclipse.lsp4j.Hover(markup);
        }
        return new org.eclipse.lsp4j.Hover(markup, toLsp(hover.range()));
    }

    static org.eclipse.lsp4j.CompletionItem toLsp(CompletionItem item) {
        org.eclipse.lsp4j.CompletionItem result = new org.eclipse.lsp4j.CompletionItem(item.label());
        result.setDetail(item.detail());
        if (item.insertText() != null) {
            result.setInsertText(item.insertText());
        }
        if (item.kind() != null) {
            result.setKind(toLsp(item.kind()));
        }
        if (item.documentation() != null) {
            result.setDocumentation(item.documentation());
        }
        if (item.textEdit() != null) {
            result.setTextEdit(org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(toLsp(item.textEdit())));
        }
        return result;
    }

    private static org.eclipse.lsp4j.CompletionItemKind toLsp(CompletionItemKind kind) {
        return switch (kind) {
            case TEXT -> org.eclipse.lsp4j.CompletionItemKind.Text;
            case METHOD -> org.eclipse.lsp4j.CompletionItemKind.Method;
            case FUNCTION -> org.eclipse.lsp4j.CompletionItemKind.Function;
            case CONSTRUCTOR -> org.eclipse.lsp4j.CompletionItemKind.Constructor;
            case FIELD -> org.eclipse.lsp4j.CompletionItemKind.Field;
            case VARIABLE -> org.eclipse.lsp4j.CompletionItemKind.Variable;
            case CLASS -> org.eclipse.lsp4j.CompletionItemKind.Class;
            case INTERFACE -> org.eclipse.lsp4j.CompletionItemKind.Interface;
            case MODULE -> org.eclipse.lsp4j.CompletionItemKind.Module;
            case PROPERTY -> org.eclipse.lsp4j.CompletionItemKind.Property;
            case ENUM -> org.eclipse.lsp4j.CompletionItemKind.Enum;
            case KEYWORD -> org.eclipse.lsp4j.CompletionItemKind.Keyword;
            case SNIPPET -> org.eclipse.lsp4j.CompletionItemKind.Snippet;
            case CONSTANT -> org.eclipse.lsp4j.CompletionItemKind.Constant;
        };
    }

    static org.eclipse.lsp4j.DocumentSymbol toLsp(DocumentSymbol symbol) {
        org.eclipse.lsp4j.DocumentSymbol result = new org.eclipse.lsp4j.DocumentSymbol(
                symbol.name(),
                toLsp(symbol.kind()),
                toLsp(symbol.range()),
                toLsp(symbol.selectionRange())
        );
        result.setDetail(symbol.detail());
        if (symbol.children() != null && !symbol.children().isEmpty()) {
            List<org.eclipse.lsp4j.DocumentSymbol> children = new ArrayList<>();
            for (DocumentSymbol child : symbol.children()) {
                children.add(toLsp(child));
            }
            result.setChildren(children);
        }
        return result;
    }

    static org.eclipse.lsp4j.SymbolKind toLsp(SymbolKind kind) {
        return switch (kind) {
            case FILE -> org.eclipse.lsp4j.SymbolKind.File;
            case MODULE -> org.eclipse.lsp4j.SymbolKind.Module;
            case NAMESPACE -> org.eclipse.lsp4j.SymbolKind.Namespace;
            case PACKAGE -> org.eclipse.lsp4j.SymbolKind.Package;
            case CLASS -> org.eclipse.lsp4j.SymbolKind.Class;
            case METHOD -> org.eclipse.lsp4j.SymbolKind.Method;
            case PROPERTY -> org.eclipse.lsp4j.SymbolKind.Property;
            case FIELD -> org.eclipse.lsp4j.SymbolKind.Field;
            case CONSTRUCTOR -> org.eclipse.lsp4j.SymbolKind.Constructor;
            case ENUM -> org.eclipse.lsp4j.SymbolKind.Enum;
            case INTERFACE -> org.eclipse.lsp4j.SymbolKind.Interface;
            case FUNCTION -> org.eclipse.lsp4j.SymbolKind.Function;
            case VARIABLE -> org.eclipse.lsp4j.SymbolKind.Variable;
            case CONSTANT -> org.eclipse.lsp4j.SymbolKind.Constant;
            case STRING -> org.eclipse.lsp4j.SymbolKind.String;
            case NUMBER -> org.eclipse.lsp4j.SymbolKind.Number;
            case BOOLEAN -> org.eclipse.lsp4j.SymbolKind.Boolean;
            case ARRAY -> org.eclipse.lsp4j.SymbolKind.Array;
            case OBJECT -> org.eclipse.lsp4j.SymbolKind.Object;
            case KEY -> org.eclipse.lsp4j.SymbolKind.Key;
            case NULL -> org.eclipse.lsp4j.SymbolKind.Null;
            case ENUM_MEMBER -> org.eclipse.lsp4j.SymbolKind.EnumMember;
            case STRUCT -> org.eclipse.lsp4j.SymbolKind.Struct;
            case EVENT -> org.eclipse.lsp4j.SymbolKind.Event;
            case OPERATOR -> org.eclipse.lsp4j.SymbolKind.Operator;
            case TYPE_PARAMETER -> org.eclipse.lsp4j.SymbolKind.TypeParameter;
        };
    }

    static org.eclipse.lsp4j.Location toLsp(Location location) {
        return new org.eclipse.lsp4j.Location(location.uri(), toLsp(location.range()));
    }

    static org.eclipse.lsp4j.Color toLsp(ColorValue color) {
        return new org.eclipse.lsp4j.Color(color.red(), color.green(), color.blue(), color.alpha());
    }

    static ColorValue fromLsp(org.eclipse.lsp4j.Color color) {
        if (color == null) {
            return null;
        }
        return new ColorValue(color.getRed(), color.getGreen(), color.getBlue(), color.getAlpha());
    }

    static org.eclipse.lsp4j.ColorInformation toLsp(net.hl.lsp.api.ColorInformation info) {
        return new org.eclipse.lsp4j.ColorInformation(toLsp(info.range()), toLsp(info.color()));
    }

    static org.eclipse.lsp4j.ColorPresentation toLsp(ColorPresentation presentation) {
        org.eclipse.lsp4j.TextEdit edit = presentation.textEdit() == null
                ? null
                : toLsp(presentation.textEdit());
        return new org.eclipse.lsp4j.ColorPresentation(presentation.label(), edit);
    }

    static org.eclipse.lsp4j.TextEdit toLsp(TextEdit edit) {
        return new org.eclipse.lsp4j.TextEdit(toLsp(edit.range()), edit.newText());
    }

    static org.eclipse.lsp4j.WorkspaceEdit toLsp(WorkspaceEdit edit) {
        Map<String, List<org.eclipse.lsp4j.TextEdit>> changes = new LinkedHashMap<>();
        for (Map.Entry<String, List<TextEdit>> entry : edit.changes().entrySet()) {
            List<org.eclipse.lsp4j.TextEdit> lspEdits = new ArrayList<>();
            for (TextEdit textEdit : entry.getValue()) {
                lspEdits.add(toLsp(textEdit));
            }
            changes.put(entry.getKey(), lspEdits);
        }
        if (edit.fileRenames().isEmpty()) {
            return new org.eclipse.lsp4j.WorkspaceEdit(changes);
        }
        // text edits first (against the old uris), then the file renames
        List<org.eclipse.lsp4j.jsonrpc.messages.Either<org.eclipse.lsp4j.TextDocumentEdit,
                org.eclipse.lsp4j.ResourceOperation>> documentChanges = new ArrayList<>();
        for (Map.Entry<String, List<org.eclipse.lsp4j.TextEdit>> entry : changes.entrySet()) {
            documentChanges.add(org.eclipse.lsp4j.jsonrpc.messages.Either.forLeft(
                    new org.eclipse.lsp4j.TextDocumentEdit(
                            new org.eclipse.lsp4j.VersionedTextDocumentIdentifier(entry.getKey(), null),
                            entry.getValue())));
        }
        for (Map.Entry<String, String> entry : edit.fileRenames().entrySet()) {
            documentChanges.add(org.eclipse.lsp4j.jsonrpc.messages.Either.forRight(
                    new org.eclipse.lsp4j.RenameFile(entry.getKey(), entry.getValue())));
        }
        return new org.eclipse.lsp4j.WorkspaceEdit(documentChanges);
    }

    static org.eclipse.lsp4j.SymbolInformation toLsp(net.hl.lsp.api.WorkspaceSymbolInfo info) {
        org.eclipse.lsp4j.SymbolInformation out = new org.eclipse.lsp4j.SymbolInformation(
                info.name(), toLsp(info.kind()), toLsp(info.location()));
        out.setContainerName(info.containerName());
        return out;
    }
}
