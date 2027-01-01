/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package net.hl.compiler.ast;

import net.thevpc.jeep.*;
import net.thevpc.jeep.util.JNodeUtils;

import java.util.Arrays;
import java.util.List;

/**
 * @author vpc
 */
public class HNThrow extends HNode {
    private HNode exceptionInstance;
    /** `yield e`: emits one element of the nearest enclosing for expression instead of throwing */
    private boolean yield;
    /** `yield *e`: emits all elements of a collection instead of throwing */
    private boolean splice;
    private HNThrow() {
        super(HNNodeId.H_THROW);
    }
    public HNThrow(HNode exceptionInstance, JToken startToken, JToken endToken) {
        super(HNNodeId.H_THROW);
        setExceptionInstance(exceptionInstance);
        setStartToken(startToken);
        setEndToken(endToken);
    }


    public boolean isYield() {
        return yield;
    }

    public HNThrow setYield(boolean yield) {
        this.yield = yield;
        return this;
    }

    public boolean isSplice() {
        return splice;
    }

    public HNThrow setSplice(boolean splice) {
        this.splice = splice;
        return this;
    }

    public HNode getExceptionInstance() {
        return exceptionInstance;
    }

    public HNThrow setExceptionInstance(HNode exceptionInstance) {
        this.exceptionInstance = JNodeUtils.bind(this,exceptionInstance,"exceptionInstance");
        return this;
    }

    @Override
    public String toString() {
        return (yield ? "yield " + (splice ? "*" : "") : "throw ") + getExceptionInstance();
    }

    public void copyFrom(JNode node,JNodeCopyFactory copyFactory) {
        super.copyFrom(node,copyFactory);
        if (node instanceof HNThrow) {
            HNThrow o = (HNThrow) node;
            this.exceptionInstance = JNodeUtils.bindCopy(this, copyFactory, o.exceptionInstance);
            this.yield = o.yield;
            this.splice = o.splice;
        }
    }

    @Override
    public List<JNode> getChildrenNodes() {
        return Arrays.asList(exceptionInstance);
    }

}
