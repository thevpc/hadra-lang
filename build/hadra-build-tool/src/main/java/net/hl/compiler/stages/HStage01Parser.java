package net.hl.compiler.stages;

import net.hl.compiler.HL;
import net.hl.compiler.parser.HTemplateExpander;
import net.hl.compiler.parser.HConstructRegistry;
import java.util.ArrayList;
import java.util.List;
import net.hl.compiler.core.types.HLJTypes;
import net.thevpc.jeep.DefaultJCompilationUnit;
import net.thevpc.jeep.JTypes;
import net.thevpc.jeep.log.LogJTextSourceReport;
import net.thevpc.jeep.source.JTextSource;
import net.thevpc.jeep.source.JTextSourceRoot;
import net.thevpc.jeep.util.JStringUtils;
import net.hl.compiler.core.HOptions;
import net.hl.compiler.core.HProject;
import net.hl.compiler.ast.HNBlock;
import net.hl.compiler.core.HTask;
import net.thevpc.nuts.util.NBlankable;

public class HStage01Parser extends AbstractHStage {

    @Override
    public HTask[] getTasks() {
        return new HTask[]{HTask.AST};
    }

    @Override
    public boolean isEnabled(HProject project, HL options) {
        return options.containsAnyTask(HTask.AST);
    }

    @Override
    public void processProject(HProject project, HOptions options) {
        JTextSourceRoot[] inputs = options.sources();
        int foundCompilationUnits = 0;
        if (inputs.length > 0) {
            if (NBlankable.isBlank(options.getProjectRoot())) {
                if (inputs.length != 1) {
                    project.log().jerror("X405", null, null, "missing source");
                    return;
                } else {
                    options.setProjectRoot(inputs[0].getId());
                }
            }
            project.setRootId(options.getProjectRoot());

            List<JTextSource> items = new ArrayList<>();
            for (JTextSourceRoot input : inputs) {
                for (JTextSource inputItem : input.iterate(new LogJTextSourceReport(project.log()))) {
                    items.add(inputItem);
                }
            }
            items = expandTemplates(items, project);
            List<String> allTexts = new ArrayList<>();
            for (JTextSource item : items) {
                allTexts.add(item.text());
            }
            HConstructRegistry.setCurrent(HConstructRegistry.scan(allTexts));
            for (JTextSource inputItem : items) {
                foundCompilationUnits++;
                DefaultJCompilationUnit c = new DefaultJCompilationUnit(inputItem, project.languageContext());
                ((HNBlock.CompilationUnitBlock) c.getAst()).setCompilationUnit(c);
                project.addCompilationUnit(c);
            }
        }
        if (foundCompilationUnits == 0 && project.log().isSuccessful()) {
            project.log().jerror("X403", null, null, "missing units to compile");
        }
        HLJTypes t = (HLJTypes) project.languageContext().types();
        t.setIndexer(project.indexer());
    }

    /** templates (`class Vec<T, \\G, int N>`) are expanded on the text, before parsing: see {@link HTemplateExpander} */
    private List<JTextSource> expandTemplates(List<JTextSource> items, HProject project) {
        List<String> texts = new ArrayList<>();
        for (JTextSource item : items) {
            texts.add(net.hl.compiler.parser.HDialectV1.rewrite(item.text()));
        }
        List<String> expanded;
        try {
            expanded = HTemplateExpander.expand(texts);
        } catch (IllegalStateException ex) {
            project.log().jerror("X410", null, null, ex.getMessage());
            return items;
        }
        List<JTextSource> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            out.add(expanded.get(i).equals(items.get(i).text()) ? items.get(i)
                    : net.thevpc.jeep.source.JTextSourceFactory.fromString(expanded.get(i), items.get(i).name()));
        }
        return out;
    }
}
