package com.lxy.marketing.service;

import com.lxy.marketing.service.RuleTreeNode.Key;
import com.lxy.marketing.service.RuleTreeNode.Outcome;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

import static com.lxy.marketing.service.RuleTreeNode.Key.*;
import static com.lxy.marketing.service.RuleTreeNode.Outcome.*;

/** 普通树与解锁树共用库存和兜底路径。定义在构造时校验，执行时只读。 */
final class RuleTreeDefinition {
    final Key root;
    private final EnumMap<Outcome, Key> routes = new EnumMap<>(Outcome.class);
    private final EnumSet<Key> nodes = EnumSet.noneOf(Key.class);

    static final class Edge {
        final Outcome outcome;
        final Key target;

        Edge(Outcome outcome, Key target) {
            this.outcome = outcome;
            this.target = target;
        }
    }

    static RuleTreeDefinition ordinary() {
        return new RuleTreeDefinition(STOCK, stockRoutes());
    }

    static RuleTreeDefinition withUnlock() {
        List<Edge> routes = new ArrayList<>(stockRoutes());
        routes.add(new Edge(UNLOCKED, STOCK));
        routes.add(new Edge(LOCKED, FALLBACK));
        return new RuleTreeDefinition(UNLOCK, routes);
    }

    private static List<Edge> stockRoutes() {
        return Arrays.asList(new Edge(STOCK_SUCCESS, END), new Edge(UNLIMITED, END),
                new Edge(SOLD_OUT, FALLBACK), new Edge(FALLBACK_DONE, END));
    }

    RuleTreeDefinition(Key root, List<Edge> edges) {
        this.root = root;
        for (Edge edge : edges) {
            if (edge == null || edge.outcome == null || edge.target == null) {
                throw new IllegalArgumentException("规则树连线不完整");
            }
            if (routes.put(edge.outcome, edge.target) != null) {
                throw new IllegalArgumentException("规则树结果重复配置：" + edge.outcome);
            }
            nodes.add(edge.outcome.source);
        }
        validate();
    }

    private void validate() {
        if ((root != UNLOCK && root != STOCK) || !nodes.contains(root)) {
            throw new IllegalArgumentException("规则树根节点缺失或非法");
        }
        for (Key target : routes.values()) {
            if (target != END && !nodes.contains(target)) {
                throw new IllegalArgumentException("规则树缺少目标节点：" + target);
            }
        }
        for (Outcome outcome : Outcome.values()) {
            if (nodes.contains(outcome.source) && !routes.containsKey(outcome)) {
                throw new IllegalArgumentException("规则树缺少分支：" + outcome);
            }
        }
        EnumSet<Key> done = EnumSet.noneOf(Key.class);
        visit(root, EnumSet.noneOf(Key.class), done);
        if (!done.equals(nodes)) {
            throw new IllegalArgumentException("规则树存在不可达节点");
        }
        if (root == UNLOCK && (routes.get(LOCKED) != FALLBACK || routes.get(UNLOCKED) != STOCK)) {
            throw new IllegalArgumentException("解锁失败必须兜底，成功必须进入库存节点");
        }
        if (routes.get(STOCK_SUCCESS) != END || routes.get(UNLIMITED) != END
                || routes.get(SOLD_OUT) != FALLBACK || routes.get(FALLBACK_DONE) != END) {
            throw new IllegalArgumentException("库存或兜底节点路径非法");
        }
    }

    // DFS 只将当前递归路径上的重复节点判为环。已校验的兜底节点可被多条路径共享。
    private void visit(Key key, EnumSet<Key> path, EnumSet<Key> done) {
        if (key == END || done.contains(key)) {
            return;
        }
        if (!path.add(key)) {
            throw new IllegalArgumentException("规则树存在循环：" + key);
        }
        for (Outcome outcome : Outcome.values()) {
            if (outcome.source == key) {
                visit(routes.get(outcome), path, done);
            }
        }
        path.remove(key);
        done.add(key);
    }

    int nodeCount() {
        return nodes.size();
    }

    Key next(Key current, Outcome outcome) {
        if (outcome == null || outcome.source != current || !routes.containsKey(outcome)) {
            throw new IllegalStateException("规则树非法跳转：" + current + " -> " + outcome);
        }
        return routes.get(outcome);
    }
}
