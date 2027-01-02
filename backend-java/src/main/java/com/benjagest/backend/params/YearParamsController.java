package com.benjagest.backend.params;

import com.benjagest.backend.auth.RequiresRole;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** PAR — "Parámetros por año": valores legales editables sin publicar versión. */
@RestController
@RequestMapping("/api/year-params")
@RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
public class YearParamsController {

    private final YearParamsService service;

    public YearParamsController(YearParamsService service) {
        this.service = service;
    }

    @GetMapping("/columns")
    public List<YearParamsService.ColumnInfo> columns() { return service.columns(); }

    @GetMapping("/years")
    public List<Integer> years() { return service.years(); }

    @GetMapping("/{year}")
    public List<YearParamsService.BlockInfo> blocks(@PathVariable("year") int year) {
        return service.blocks(year);
    }

    @GetMapping("/{year}/{block}")
    public List<Map<String, String>> rows(@PathVariable("year") int year, @PathVariable("block") String block) {
        return service.rows(year, block);
    }

    @PutMapping("/{year}/{block}")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT"})
    public List<Map<String, String>> save(@PathVariable("year") int year, @PathVariable("block") String block,
                                          @RequestBody List<Map<String, String>> rows) {
        return service.save(year, block, rows);
    }

    @PostMapping("/{year}/clone")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT"})
    public List<String> cloneInto(@PathVariable("year") int year) { return service.cloneInto(year); }
}
