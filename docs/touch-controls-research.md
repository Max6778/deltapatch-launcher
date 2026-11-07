# What the Android port's touch controls are made of (from the PC-vs-Android code diff)

Compared: PC chapter 3 `data.win` (Steam) vs the port's `chapter3.droid`. Same engine format: the GEN8 header has the
same bytecode version and the same window/room settings; the differing bytes are only file offsets.

## Android-only assets (everything the touch UI needs)
* 13 sprites: spr_control_zkey, spr_control_xkey, spr_control_ckey, spr_control_return, spr_joybase, spr_joystick,
  spr_slider, spr_slider_button, spr_bugbutton, spr_outputbutton, spr_custom_box_nocrash, spr_excl_key, spr_f1_key
* 3 objects: obj_mobilecontroller (persistent; draws the joystick and Z/X/C, handles the cheat/edit logic),
  obj_debugcontrollertouch, obj_controller_edit (layout editor reached from the settings menu)
* 19 scripts: scr_init_touch_controls, create_virtual_button, delete_virtual_button, vJoystick_default,
  vJoystick_default_pos, scr_mobile_check, scr_pc_check, scr_console_check, scr_NineBySixteen_check, load_wad,
  array_delete_ext, 7 x device_mouse_*_to_gui helpers

## How it works
* Z / X / C: GameMaker's built-in `virtual_key_add(x, y, w, h, key)` rectangles mapped to `global.input_k[4..6]`.
* Joystick: drawn in GML; obj_mobilecontroller calls `keyboard_key_press(global.input_k[0..3])` for the arrows.
* Settings in `touchconfig.ini` / `virtualcontrolconfig.ini` (opacity, dead zones, button positions).

## Minimum integration into a PC file
1. Add the 13 sprites, 3 objects and 19 scripts above.
2. Call `scr_init_touch_controls();` at the top of `obj_initializer2_Create_0` (it creates obj_mobilecontroller).
3. Two small fixes: the async-event guard and the Android music dir. The texture-prefetch edit was tried and removed (black screen); the mic check is left alone (no mic).
4. Optional: the settings-menu entry in obj_darkcontroller_Step_0 that opens obj_controller_edit.
Everything else in the diff (about 40 scripts) is either a v0.0.103 -> v0.0.105 game update or sprite-index renumbering.

## Implemented as
`scripts/AndroidPort.csx` + workflow `port-android.yml` (UndertaleModTool source API: `CodeImportGroup` for code and
objects, copied `UndertaleEmbeddedTexture` / `UndertaleTexturePageItem` / `UndertaleSprite` for the sprites).

## Hard part
Scripts and objects can be added with UndertaleModTool's `ImportGMLString` and object API. The 13 sprites need their
pixels copied between the two files' texture pages (export from the Android file, import into the PC file).
This must run in UndertaleModCli (GitHub Actions), not inside the launcher.

## Until that exists
The launcher's Java overlay sends real key events (arrows, Z, X, C) for chapters built from a PC file. Untested.
