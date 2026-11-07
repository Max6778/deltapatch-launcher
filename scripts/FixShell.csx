using System;
using System.Text.RegularExpressions;
using UndertaleModLib;
using UndertaleModLib.Compiler;
using UndertaleModLib.Decompiler;
using UndertaleModLib.Models;

// Fixes the APK's own game file (assets/game.droid, the chapter-select shell that runs first):
// its controller handler crashes with "DoAdd :1: undefined value" when Android sends an event
// whose text values are missing (permission dialog closing, controller or Bluetooth change).
// Usage: UndertaleModCli load assets/game.droid -s FixShell.csx -o fixed.droid -f

EnsureDataLoaded();

CodeImportGroup group = new CodeImportGroup(Data);
int queued = 0;

void Edit(string codeName, string what, string pattern, string replacement)
{
    UndertaleCode code = Data.Code.ByName(codeName);
    if (code == null) { Console.WriteLine("MISSING ENTRY " + codeName); return; }
    string text = GetDecompiledText(code);
    if (!Regex.IsMatch(text, pattern, RegexOptions.None, TimeSpan.FromSeconds(10)))
    {
        Console.WriteLine("NOT FOUND (already fixed?) " + codeName + ": " + what);
        return;
    }
    group.QueueRegexFindReplace(codeName, pattern, replacement);
    Console.WriteLine("queued " + codeName + ": " + what);
    queued++;
}

Edit("gml_Object_obj_gamecontroller_Other_75", "event text can be undefined",
    @"show_debug_message\(""\*\*\*\*\* Event = "" \+ ds_map_find_value\(async_load, ""event_type""\)\);",
    "show_debug_message(\"***** Event = \" + string(ds_map_find_value(async_load, \"event_type\")));");

foreach (string handler in new[] { "gml_Object_obj_gamecontroller_Other_75", "gml_Object_obj_gamecontroller_Step_1" })
{
    Edit(handler, "controller name can be undefined",
        @"var gamepad_description = gamepad_get_description\(gamepad_id\);",
        "var gamepad_description = gamepad_get_description(gamepad_id);\n    if (is_undefined(gamepad_description))\n    {\n        gamepad_description = \"Unknown controller\";\n    }");
}

Edit("gml_Object_obj_gamecontroller_Other_75", "controller type text",
    @""" \+ gamepad_type \+ "" \| "" \+ gamepad_description\)",
    "\" + string(gamepad_type) + \" | \" + string(gamepad_description))");

if (queued == 0)
{
    Console.WriteLine("Nothing to change.");
    return;
}
group.Import();
Console.WriteLine("DONE: " + queued + " edits");
