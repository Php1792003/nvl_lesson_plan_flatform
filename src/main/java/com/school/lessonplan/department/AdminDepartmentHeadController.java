package com.school.lessonplan.department;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequestMapping("/admin/department-heads")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDepartmentHeadController {

    private final DepartmentHeadMonitorService monitorService;

    public AdminDepartmentHeadController(DepartmentHeadMonitorService monitorService) {
        this.monitorService = monitorService;
    }

    @GetMapping
    public String listDepartmentHeads(
            @RequestParam(name = "period", defaultValue = "30d") String period,
            @RequestParam(name = "group", required = false) String group,
            @RequestParam(name = "level", required = false) String level,
            @RequestParam(name = "search", required = false) String search,
            @RequestParam(name = "sort", defaultValue = "group") String sort,
            Model model) {

        DepartmentHeadMonitorService.DepartmentHeadOverview overview =
            monitorService.getOverview(period, group, level, search, sort);

        model.addAttribute("overview", overview);
        model.addAttribute("period", overview.period());
        model.addAttribute("selectedGroup", group != null ? group : "");
        model.addAttribute("selectedLevel", level != null ? level : "");
        model.addAttribute("search", search != null ? search : "");
        model.addAttribute("sort", sort != null ? sort : "group");
        model.addAttribute("coreGroups", DepartmentHeadMonitorService.CORE_GROUPS);
        model.addAttribute("activityLevels", DepartmentHeadMonitorService.ActivityLevel.values());

        return "admin/department-heads/department-head-list";
    }

    @GetMapping("/{id}")
    public String viewDepartmentHeadDetail(
            @PathVariable("id") Long id,
            @RequestParam(name = "period", defaultValue = "30d") String period,
            Model model) {

        DepartmentHeadMonitorService.DepartmentHeadDetail detail =
            monitorService.getDepartmentHeadDetail(id, period);

        model.addAttribute("detail", detail);
        model.addAttribute("summary", detail.summary());
        model.addAttribute("period", detail.period());

        return "admin/department-heads/department-head-detail";
    }
}
