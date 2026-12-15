// ApplyChessMod.csx -- code edits for the chess Omega Flowey mod (boss look).
// Run AFTER "project build" (which imports the sprites):
//   UndertaleModCli load rebuilt/stage1.droid -s ApplyChessMod.csx -o rebuilt/game_chess.droid -f
using System;
using UndertaleModLib.Compiler;

CodeImportGroup group = new(Data);
void Rx(string entry, string pattern, string replacement) => group.QueueRegexFindReplace(entry, pattern, replacement);

// ---------------------------------------------------------------------------------------------
// 1) TV: new portrait frame. Screen window moved to (x+16, y+30) size 90x146; faces are 90x146 sprites drawn 1:1.
// ---------------------------------------------------------------------------------------------
string tv = "gml_Object_obj_floweyx_tv_Draw_0";
{
    Rx(tv, @"ossafe_fill_rectangle\(x \+ 20, y \+ (?:50|10), x \+ 160, y \+ 140\)", @"ossafe_fill_rectangle(x + 16, y + 30, x + 106, y + 176)");
    Rx(tv, @"size \+ 0\.9 \+ random\(0\.1\), size \+ random\(0\.1\) \+ 0\.4", @"size + 0.5 + random(0.1), size + random(0.1) + 0.89");
    Rx(tv, @"x \+ 20 \+ random\(4\), y \+ 50 \+ random\(4\)", @"x + 16 + random(4), y + 30 + random(4)");
    Rx(tv, @"spr_noise, random\(3\), x \+ 26, y \+ 50, 1\.2, 1,", @"spr_noise, random(3), x + 16, y + 30, 0.9, 1.46,");
    Rx(tv, @"x \+ 21 \+ random\(2\), y \+ 56 \+ random\(2\), 2\.9 \+ random\(0\.1\), 2\.9 \+ random\(0\.1\)", @"x + 16 + random(2), y + 30 + random(2), 1 + random(0.02), 1 + random(0.02)");
    Rx(tv, @"spr_tv_exface, tt, x \+ 13, y \+ 50", @"spr_tv_exface, tt, x + 16, y + 30");
    Rx(tv, @"spr_tv_warning, 0, x \+ 20, y \+ 50", @"spr_tv_warning, 0, x + 16, y + 30");
    Rx(tv, @"x \+ 80 \+ random\(3\), y \+ 110 \+ random\(3\)", @"x + 61 + random(3), y + 98 + random(3)");
    Rx(tv, @"x \+ 80, y \+ 90 \+ \(sin", @"x + 61, y + 98 + (sin");
    Rx(tv, @"(spr_tv_floweyx_[a-z_]+, [^,]+, x \+ )25( \+ random\(2\))?, y \+ 65([^,]*), 1\.3, 1,", @"${1}16${2}, y + 30${3}, 1, 1,");
}

// ---------------------------------------------------------------------------------------------
// 2) Boss layout: whole boss is drawn at 0.5 scale of the artwork, origin (55, 0) on the 640x480 screen.
// ---------------------------------------------------------------------------------------------
string master = "gml_Object_obj_flowey_master_Create_0";
group.QueueFindReplace(master, "tv = instance_create(235, -32, obj_floweyx_tv);", "tv = instance_create(260, 5, obj_floweyx_tv);");
group.QueueFindReplace(master, "behind = instance_create(140, 10, obj_floweyx_behind);", "behind = instance_create(55, 0, obj_floweyx_behind);");

// Left eye: eye sprite at (140,86); pupil follows the soul
group.QueueReplace("gml_Object_obj_floweyx_lefteye_Draw_0", @"
var ex, ey, tx, ty, dd, dr, px, py;
ex = 200;
ey = 125;
tx = ex;
ty = ey;
if (instance_exists(obj_vsflowey_heart))
{
    tx = obj_vsflowey_heart.x;
    ty = obj_vsflowey_heart.y;
}
dd = min(7, point_distance(ex, ey, tx, ty) / 25);
dr = point_direction(ex, ey, tx, ty);
px = (ex - 2.5) + lengthdir_x(dd, dr);
py = (ey - 2.5) + lengthdir_y(dd * 0.6, dr);
draw_sprite(spr_lefteye_overlay, 0, 140, 86);
draw_sprite(spr_lefteye_pupil, 0, px, py);
");

// Right eye: eye sprite at (378,84); pupil follows the soul
group.QueueReplace("gml_Object_obj_floweyx_flipeye_Draw_0", @"
var ex, ey, tx, ty, dd, dr, px, py;
ex = 438;
ey = 124;
tx = ex;
ty = ey;
if (instance_exists(obj_vsflowey_heart))
{
    tx = obj_vsflowey_heart.x;
    ty = obj_vsflowey_heart.y;
}
dd = min(7, point_distance(ex, ey, tx, ty) / 25);
dr = point_direction(ex, ey, tx, ty);
px = (ex + 3) + lengthdir_x(dd, dr);
py = (ey + 2.5) + lengthdir_y(dd * 0.6, dr);
draw_sprite(spr_flipeye_bg, 0, 378, 84);
draw_sprite(spr_flipeye_iris, 0, px, py);
");

// Old Flowey parts that are not in the new artwork: draw nothing
string hidden = "var hidden_unused = 0;";
group.QueueReplace("gml_Object_obj_floweyx_mouth_Draw_0", hidden);
group.QueueReplace("gml_Object_obj_fleshface_Draw_0", hidden);
group.QueueReplace("gml_Object_obj_floweypipetest_Draw_0", hidden);
group.QueueReplace("gml_Object_obj_floweypipetest_2_Draw_0", hidden);
group.QueueReplace("gml_Object_obj_floweypipetest_3_Draw_0", hidden);

CompileResult result = group.Import(false);
if (!result.Successful)
{
    Console.Error.WriteLine("ApplyChessMod: code import FAILED:\n" + result.PrintAllErrors(false));
    throw new Exception("ApplyChessMod failed");
}
Console.WriteLine("ApplyChessMod: boss look code applied.");
