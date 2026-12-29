package net.hl.compiler.ast;

import net.thevpc.jeep.JNode;
import net.thevpc.jeep.JNodeCopyFactory;
import net.thevpc.jeep.JNodeFindAndReplace;
import net.thevpc.jeep.JToken;
import net.thevpc.jeep.util.JNodeUtils;

import java.util.Collections;
import java.util.List;

/**
 * {@code new T(args) { members }}: an object of an anonymous class. The class is an ordinary {@link HNDeclareType} (generated name, {@code T}
 * as its only parent, the arguments are those of the parent's constructor); this node is the expression that creates it, and the place the
 * generated Java prints the class in.
 */
public class HNAnonymousNew extends HNode {
    private HNDeclareType declaration;

    protected HNAnonymousNew() {
        super(HNNodeId.H_ANONYMOUS_NEW);
    }

    public HNAnonymousNew(HNDeclareType declaration, JToken startToken, JToken endToken) {
        this();
        setDeclaration(declaration);
        setStartToken(startToken);
        setEndToken(endToken);
    }

    public HNDeclareType getDeclaration() {
        return declaration;
    }

    public HNAnonymousNew setDeclaration(HNDeclareType declaration) {
        this.declaration = JNodeUtils.bind(this, declaration, "declaration");
        return this;
    }

    @Override
    public List<JNode> getChildrenNodes() {
        return Collections.singletonList(declaration);
    }

    @Override
    protected void findAndReplaceChildren(JNodeFindAndReplace findAndReplace) {
        JNodeUtils.findAndReplaceNext(this, findAndReplace, this::getDeclaration, this::setDeclaration);
    }

    @Override
    public void copyFrom(JNode node, JNodeCopyFactory copyFactory) {
        super.copyFrom(node, copyFactory);
        if (node instanceof HNAnonymousNew) {
            this.declaration = JNodeUtils.bindCopy(this, copyFactory, ((HNAnonymousNew) node).declaration);
        }
    }

    @Override
    public String toString() {
        return "new " + declaration.getName() + "{…}";
    }
}
