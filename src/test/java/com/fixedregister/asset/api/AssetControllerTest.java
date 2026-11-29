package com.fixedregister.asset.api;

import com.fixedregister.exception.ApiError;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Paging and sorting of the asset list: only known columns reach the query. */
class AssetControllerTest {

    @Test
    void sortsByKnownColumnsOnly() {
        Pageable p = AssetController.pageable(2, 50, "name,desc");
        assertThat(p.getPageNumber()).isEqualTo(2);
        assertThat(p.getPageSize()).isEqualTo(50);
        assertThat(p.getSort().getOrderFor("name").getDirection()).isEqualTo(Sort.Direction.DESC);
        assertThat(AssetController.pageable(0, 25, null).getSort().isSorted()).isFalse();
        assertThat(AssetController.pageable(0, 25, "acquisitionCost").getSort().getOrderFor("acquisitionCost").getDirection())
                .isEqualTo(Sort.Direction.ASC);
        assertThatThrownBy(() -> AssetController.pageable(0, 25, "attributes; drop table asset"))
                .isInstanceOf(ApiError.class).hasMessageContaining("Cannot sort");
        assertThat(AssetController.pageable(0, 1000, null).getPageSize()).isLessThanOrEqualTo(100);
    }

    @Test
    void aFileIsEvidenceOnlyWhenLocked() {
        assertThat(new AssetController.AttachMediaRequest(null, null).locked()).isFalse();
        assertThat(new AssetController.AttachMediaRequest(null, false).locked()).isFalse();
        assertThat(new AssetController.AttachMediaRequest(null, true).locked()).isTrue();
    }
}
