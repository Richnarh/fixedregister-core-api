package com.fixedregister.organisation.application;

import com.fixedregister.access.application.BranchScope;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** ltree path maths behind move, cycle and depth checks, and branch scope reach. */
class BranchTreeMathTest {

    @Test
    void subtreeIsByWholeLabels() {
        assertThat(BranchService.isInSubtree("b1.b4.b9", "b1.b4")).isTrue();
        assertThat(BranchService.isInSubtree("b1.b4", "b1.b4")).isTrue();
        // b1.b40 is not under b1.b4
        assertThat(BranchService.isInSubtree("b1.b40", "b1.b4")).isFalse();
        assertThat(BranchService.isInSubtree("b1", "b1.b4")).isFalse();
    }

    @Test
    void depthOfTheDeepestBranchAfterAMove() {
        // subtree b2 (depth 2) reaching depth 4, moved under a depth-3 branch: its top becomes 4, deepest 6
        assertThat(BranchService.newDepthOfDeepest(4, 2, 4)).isEqualTo(6);
        assertThat(BranchService.newDepthOfDeepest(3, 3, 1)).isEqualTo(1);
    }

    @Test
    void scopeReachesSubtreesOnly() {
        BranchScope scope = new BranchScope(false, List.of("b1.b2", "b7"));
        assertThat(scope.reaches("b1.b2")).isTrue();
        assertThat(scope.reaches("b1.b2.b5")).isTrue();
        assertThat(scope.reaches("b1")).isFalse();
        assertThat(scope.reaches("b1.b20")).isFalse();
        assertThat(scope.reaches("b7.b8")).isTrue();
        assertThat(scope.sqlArray()).isEqualTo("{b1.b2,b7}");
        assertThat(BranchScope.everything().reaches("anything")).isTrue();
    }
}
