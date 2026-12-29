package com.replayx.gui;

/**
 * Exact color palette sampled directly from the ReplayX reference UI.
 */
public final class ThemeColors {
	private ThemeColors() {
	}

	// Backdrop & panel surfaces
	public static final int BACKDROP_DIM       = 0x6606020F;
	public static final int PANEL_BG_TOP       = 0xF5110B22;
	public static final int PANEL_BG_BOTTOM    = 0xFA0B0717;
	public static final int HEADER_BG_LEFT     = 0xFF130B28;
	public static final int HEADER_BG_RIGHT    = 0xFF211240;

	// Cards & rows
	public static final int CARD_BG            = 0xEB151027;
	public static final int CARD_BG_HOVER      = 0xF01C1435;
	public static final int ABOUT_BG           = 0xEE100C20;
	public static final int STATUS_BG          = 0xF00D0A1A;
	public static final int ROW_BORDER         = 0xCC4B2E78;
	public static final int ROW_BORDER_HOVER   = 0xEE8E58DA;

	// Neon purple borders & glow
	public static final int OUTER_GLOW_SOFT    = 0x2A8A4CE8;
	public static final int OUTER_GLOW_MID     = 0x55A058F5;
	public static final int OUTER_BORDER       = 0xE67844C2;
	public static final int OUTER_BORDER_LIGHT = 0xFFAB6CFF;
	public static final int DIVIDER_LINE       = 0xD88A52DA;
	public static final int INNER_DIVIDER      = 0xAA6A43A2;

	// Controls
	public static final int ICON_BOX_BG        = 0xFF16102E;
	public static final int ICON_BOX_BORDER    = 0xFF9F5CE8;
	public static final int BADGE_BG           = 0xE8130D26;
	public static final int BADGE_BORDER       = 0xCC8D52DC;

	public static final int TOGGLE_ON_BG       = 0xFF8C52E2;
	public static final int TOGGLE_ON_BG_TOP   = 0xFFA268F5;
	public static final int TOGGLE_ON_BORDER   = 0xFFD0A0FF;
	public static final int TOGGLE_OFF_BG      = 0xFF1A152B;
	public static final int TOGGLE_OFF_BORDER  = 0xFF5D4682;
	public static final int TOGGLE_KNOB        = 0xFFF2EEFA;

	public static final int ARROW_BTN_BG       = 0xFF281C44;
	public static final int ARROW_BTN_HOVER    = 0xFF3E296B;
	public static final int ARROW_BTN_BORDER   = 0xFF7B4EC2;
	public static final int VALUE_BOX_BG       = 0xFF0A0716;
	public static final int VALUE_BOX_BORDER   = 0xFF4D3475;

	public static final int START_BTN_TOP      = 0xFF6B36BA;
	public static final int START_BTN_BOT      = 0xFF481F88;
	public static final int START_BTN_HOVER_T  = 0xFF8046D6;
	public static final int START_BTN_HOVER_B  = 0xFF5B2AA6;
	public static final int START_BTN_BORDER   = 0xFFB97EFF;

	public static final int STOP_BTN_TOP       = 0xFFB33262;
	public static final int STOP_BTN_BOT       = 0xFF7A1D42;
	public static final int STOP_BTN_BORDER    = 0xFFFF7BA8;

	public static final int BOTTOM_BTN_BG      = 0xF017112B;
	public static final int BOTTOM_BTN_HOVER   = 0xF0251A45;
	public static final int BOTTOM_BTN_BORDER  = 0xCC7B4BC0;

	public static final int DELETE_HOVER_BG    = 0xF02F142C;
	public static final int DELETE_HOVER_BRD   = 0xEEB8529E;

	// Status dot
	public static final int STATUS_RING_BG     = 0xFF22103E;
	public static final int STATUS_RING_BORDER = 0xCC6B3DA8;
	public static final int STATUS_REC_DOT     = 0xFFFF4F79;
	public static final int STATUS_REC_RING    = 0x55FF4F79;

	// Typography
	public static final int TITLE_LIGHT        = 0xFFD9A6FF;
	public static final int TITLE_SHADOW       = 0xFF2C1452;
	public static final int TEXT_PRIMARY       = 0xFFF5F1FC;
	public static final int TEXT_SECONDARY     = 0xFFADA2C8;
	public static final int TEXT_ACCENT        = 0xFFC593FF;
	public static final int TEXT_HINT          = 0xFFBA84FA;
	public static final int HINT_LINE          = 0xBB8950D8;
}
