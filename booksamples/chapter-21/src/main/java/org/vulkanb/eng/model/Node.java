package org.vulkanb.eng.model;

import org.joml2.Float4x4;

import java.util.*;

public class Node {

    private final List<Node> children;
    private final String name;
    private final Float4x4 nodeTransformation;
    private final Node parent;

    public Node(String name, Node parent, Float4x4 nodeTransformation) {
        this.name = name;
        this.parent = parent;
        this.nodeTransformation = nodeTransformation;
        this.children = new ArrayList<>();
    }

    public void addChild(Node node) {
        this.children.add(node);
    }

    public List<Node> getChildren() {
        return children;
    }

    public String getName() {
        return name;
    }

    public Float4x4 getNodeTransformation() {
        return nodeTransformation;
    }

    public Node getParent() {
        return parent;
    }
}
