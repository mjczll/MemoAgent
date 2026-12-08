package com.memoagent.controller;

import com.memoagent.common.Result;
import com.memoagent.service.SemanticSearchService;
import com.memoagent.service.impl.GlobalSearchService;
import com.memoagent.vo.SearchResultVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/** GET /api/search —— 语义检索入口（日记编辑器的相关记录召回走这里）；GET /api/search/keyword —— 全局搜索页的关键词检索。 */
@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private final SemanticSearchService semanticSearchService;
    private final GlobalSearchService globalSearchService;

    @GetMapping
    public Result<SearchResultVO> search(@RequestParam(required = false) String q,
                                         @RequestParam(required = false) String kinds,
                                         @RequestParam(required = false) Integer topK,
                                         @RequestParam(required = false) Double minScore) {
        return Result.ok(semanticSearchService.search(q, parseKinds(kinds), topK, minScore));
    }

    /** 全局搜索页：关键词 LIKE + 标签，可解释、可预期；模糊回忆交给对话召回的语义链路。 */
    @GetMapping("/keyword")
    public Result<SearchResultVO> keyword(@RequestParam(required = false) String q,
                                          @RequestParam(required = false) Integer topK) {
        return Result.ok(globalSearchService.search(q, topK));
    }

    private List<String> parseKinds(String kinds) {
        if (kinds == null || kinds.isBlank()) {
            return null;
        }
        return Arrays.stream(kinds.split(",")).map(String::trim).toList();
    }
}
