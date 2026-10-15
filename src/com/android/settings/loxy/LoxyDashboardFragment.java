/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.settings.loxy;

/**
 * Top level "Loxy UI" hub (Settings > Loxy UI). Opens loxy_ui_main which links
 * to every customization page. Also the target of the lock screen clock
 * long-press shortcut (argument "loxy_page" selects a sub page directly).
 */
public class LoxyDashboardFragment extends LoxyPageFragment {
    @Override
    protected String defaultPage() {
        return "loxy_ui_main";
    }
}
