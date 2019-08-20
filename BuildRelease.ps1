if (-not (test-path "$env:ProgramFiles\7-Zip\7z.exe")) {throw "$env:ProgramFiles\7-Zip\7z.exe needed"}
set-alias sz "$env:ProgramFiles\7-Zip\7z.exe"

$Source = "C:\dev\Starsector\mods\CoOpCombat"
$Target = "C:\dev\src\starsectorcoopcombat\CoOpCombat.3.4.zip"

del $Target

sz a -tzip -mx=9 $Target $Source
sz l $Target