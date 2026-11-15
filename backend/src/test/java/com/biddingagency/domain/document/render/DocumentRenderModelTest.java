package com.biddingagency.domain.document.render;

import com.biddingagency.domain.document.render.DocumentRenderModel.Block;
import com.biddingagency.domain.document.render.DocumentRenderModel.ListBlock;
import com.biddingagency.domain.document.render.DocumentRenderModel.Para;
import com.biddingagency.domain.document.render.DocumentRenderModel.Run;
import com.biddingagency.domain.document.render.DocumentRenderModel.Table;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.biddingagency.domain.document.render.TipTapJson.bold;
import static com.biddingagency.domain.document.render.TipTapJson.bulletList;
import static com.biddingagency.domain.document.render.TipTapJson.doc;
import static com.biddingagency.domain.document.render.TipTapJson.italic;
import static com.biddingagency.domain.document.render.TipTapJson.orderedList;
import static com.biddingagency.domain.document.render.TipTapJson.paragraph;
import static com.biddingagency.domain.document.render.TipTapJson.table;
import static com.biddingagency.domain.document.render.TipTapJson.text;
import static org.assertj.core.api.Assertions.assertThat;

/** TC-DOC-561 ~ 563: 버전 내용을 그릴 블록으로 해석 (CR-173 4회차, BIZ-153) */
class DocumentRenderModelTest {

    @Test
    @DisplayName("TC-DOC-561 해석_표가표로")
    @SuppressWarnings("unchecked")
    void 해석_표가표로() {
        List<Block> blocks = DocumentRenderModel.parse(doc(table(List.of("Role", "Name"),
                List.of("PM", "Kim"), List.of("QC", "Lee"))));

        Table t = (Table) blocks.get(0);
        assertThat(List.<Object>of(blocks.size(), t.columns(),
                t.rows().stream().filter(DocumentRenderModel.Row::header).count(),
                t.rows().stream().filter(r -> !r.header()).count()))
                .containsExactly(1, 2, 1L, 2L);
    }

    @Test
    @DisplayName("TC-DOC-562 해석_굵게기울임살림")
    void 해석_굵게기울임살림() {
        List<Block> blocks = DocumentRenderModel.parse(doc(paragraph(text("plain "), bold("strong "), italic("soft"))));

        List<Run> runs = ((Para) blocks.get(0)).runs();
        assertThat(runs).extracting(Run::text, Run::bold, Run::italic).containsExactly(
                org.assertj.core.groups.Tuple.tuple("plain ", false, false),
                org.assertj.core.groups.Tuple.tuple("strong ", true, false),
                org.assertj.core.groups.Tuple.tuple("soft", false, true));
    }

    @Test
    @DisplayName("TC-DOC-563 해석_목록살림")
    void 해석_목록살림() {
        List<Block> blocks = DocumentRenderModel.parse(doc(bulletList("a", "b"), orderedList("one", "two")));

        assertThat(blocks).extracting(b -> ((ListBlock) b).ordered(), b -> ((ListBlock) b).items().size())
                .containsExactly(org.assertj.core.groups.Tuple.tuple(false, 2), org.assertj.core.groups.Tuple.tuple(true, 2));
    }
}
