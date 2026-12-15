// ApplyChessMod.csx -- code edits for the chess Omega Flowey mod.
// Run AFTER "project build" (which imports the sprites):
//   UndertaleModCli load rebuilt/game.droid -s ApplyChessMod.csx -o rebuilt/game_chess.droid -f
using System;
using UndertaleModLib.Compiler;

CodeImportGroup group = new(Data);

// --- TV: faces are now 140x90 sprites drawn 1:1 on the TV screen (was 43x29 scaled 2.9, 90x91 scaled 1.3)
string tv = "gml_Object_obj_floweyx_tv_Draw_0";

// normal face frames
group.QueueFindReplace(tv,
    "x + 21 + random(2), y + 56 + random(2), 2.9 + random(0.1), 2.9 + random(0.1)",
    "x + 20 + random(2), y + 50 + random(2), 1 + random(0.02), 1 + random(0.02)");

// laugh / smile / laugh_o / laugh_piss frames: x+25 -> x+20, y+65 -> y+50, xscale 1.3 -> 1
group.QueueRegexFindReplace(tv, @"(spr_tv_floweyx_[a-z_]+, [^,]+, x \+ )25", "${1}20");
group.QueueRegexFindReplace(tv, @"(spr_tv_floweyx_[a-z_]+, [^,]+, x \+ 20[^,]*, y \+ )65", "${1}50");
group.QueueRegexFindReplace(tv, @"(spr_tv_floweyx_[a-z_]+, [^,]+, x \+ 20[^,]*, y \+ 50[^,]*, )1\.3,", "${1}1,");

CompileResult result = group.Import(false);
if (!result.Successful)
{
    Console.Error.WriteLine("ApplyChessMod: code import FAILED:\n" + result.PrintAllErrors(false));
    throw new Exception("ApplyChessMod failed");
}
Console.WriteLine("ApplyChessMod: TV draw code patched.");
