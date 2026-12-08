package com.toeic.ai.toeic_api.settings;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings")
public class PublicSystemSettingsController {
    private final SystemSettingsService settingsService;

    public PublicSystemSettingsController(SystemSettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping("/public")
    public PublicSystemSettings getPublic() {
        return settingsService.getPublicSettings();
    }
}
