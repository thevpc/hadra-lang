package net.hl.compiler.index;

import net.hl.compiler.ast.HNAnnotationCall;
import net.hl.compiler.ast.HNIdentifier;
import net.hl.compiler.ast.HNTypeTokenSpecialAnnotation;
import net.hl.compiler.ast.HNode;
import net.thevpc.jeep.JAnnotationInstance;
import net.thevpc.jeep.JAnnotationInstanceField;

import java.util.LinkedHashMap;
import java.util.Map;

public class AnnInfo {
    private String fullName;
    private Map<String,AnnValue> values=new LinkedHashMap<>();

    public AnnInfo() {
    }
    public AnnInfo(String name) {
        this.fullName=name;
    }

    public AnnInfo(String fullName, Map<String, AnnValue> values) {
        this.fullName = fullName;
        this.values = values;
    }

    public AnnInfo(HNAnnotationCall a) {
        if (a.getName() instanceof HNTypeTokenSpecialAnnotation) {
            this.fullName = ((HNTypeTokenSpecialAnnotation) (a.getName())).getStartToken().sval;
        } else if (a.getName() instanceof net.hl.compiler.ast.HNTypeToken) {
            // `@open`, `@export`: any annotation is known by the name it was written with
            this.fullName = ((net.hl.compiler.ast.HNTypeToken) a.getName()).getTypename() == null ? String.valueOf(a.getName()) : ((net.hl.compiler.ast.HNTypeToken) a.getName()).getTypename().toString();
        } else {
            throw new IllegalArgumentException("unsupported annotation name");
        }
        HNode[] args = a.getArgs();
        for (int i = 0; i < args.length; i++) {
            HNode arg = args[i];
            String key = args.length == 1 ? "value" : String.valueOf(i);
            HNode v = arg;
            if (arg instanceof net.hl.compiler.ast.HNamedNode) {
                net.hl.compiler.ast.HNamedNode named = (net.hl.compiler.ast.HNamedNode) arg;
                key = named.getName() == null ? key : named.getName().sval;
                v = named.getNode();
            }
            AnnValue av = annValue(v);
            if (av != null) {
                values.put(key, av);
            }
        }
    }

    private static AnnValue annValue(HNode n) {
        if (n == null) {
            return null;
        }
        if (n instanceof net.hl.compiler.ast.HNLiteral) {
            Object v = ((net.hl.compiler.ast.HNLiteral) n).getValue();
            if (v instanceof Enum<?>) {
                return new AnnValue(new EnumVal("", String.valueOf(v)));
            }
            if (v instanceof String || v instanceof Number || v instanceof Boolean || v instanceof Character) {
                return new AnnValue(v);
            }
            return new AnnValue(String.valueOf(v));
        }
        if (n instanceof net.hl.compiler.ast.HNBrackets) {
            Map<String, AnnValue> unused = new LinkedHashMap<>();
            java.util.List<AnnValue> items = new java.util.ArrayList<>();
            for (HNode item : ((net.hl.compiler.ast.HNBrackets) n).getItems()) {
                AnnValue v = annValue(item);
                if (v != null) {
                    items.add(v);
                }
            }
            return new AnnValue(items);
        }
        if (n instanceof net.hl.compiler.ast.HNTypeToken) {
            return new AnnValue(new TypeValue(((net.hl.compiler.ast.HNTypeToken) n).getTypename().fullName()));
        }
        return new AnnValue(String.valueOf(n));
    }
    //TODO FIX ME
    public AnnInfo(JAnnotationInstance a) {
        this.fullName=a.getName();
        for (JAnnotationInstanceField arg : a.getFields()) {
            values.put(arg.getName(),new AnnValue(arg.getValue()));
        }
    }

    public String getName() {
        return fullName;
    }

    public AnnInfo setFullName(String fullName) {
        this.fullName = fullName;
        return this;
    }

    public Map<String, AnnValue> getValues() {
        return values;
    }

    public AnnInfo setValues(Map<String, AnnValue> values) {
        this.values = values;
        return this;
    }
}
