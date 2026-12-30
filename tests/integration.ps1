<#
Voxelyn Carry on a real dedicated server, with real (bot) players from the Voxelyn loader's gameplay test mod.
Uses the loader repository's integration helpers, so it needs a built Voxelyn checkout:

    cd <voxelyn>;  .\gradlew.bat :loader:benchDist :testmods:gameplay:jar
    cd <this repo>; .\gradlew.bat build -PvoxelynDir=<voxelyn>
    .\tests\integration.ps1 -VoxelynDir <voxelyn>

Everything happens at x=100 and beyond, outside the chunk the gameplay test mod treats as a claim, except the
claim check itself.
#>
param([string]$VoxelynDir = "$PSScriptRoot\..\..\inecraft-modapi")
$VoxelynDir = (Resolve-Path $VoxelynDir).Path
. "$VoxelynDir\tests\integration\lib.ps1"
$script:Work = Join-Path $PSScriptRoot "work"   # test servers live in this repo, not in the loader's

$jar = (Get-ChildItem "$PSScriptRoot\..\build\libs\voxelyn-carry-*.jar" | Where-Object { $_.Name -notmatch 'sources|gametest' } | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
$bots = "$VoxelynDir\testmods\gameplay\build\libs\gameplay-0.1.0.jar"
foreach ($j in $jar, $bots) { if (-not $j -or -not (Test-Path $j)) { throw "a jar is missing ($j): see the top of this file" } }

$T = "carry"
$d = New-TestServer $T @($jar, $bots)
$chest = 'minecraft:chest{Items:[{Slot:3b,id:"minecraft:diamond",count:7},{Slot:26b,id:"minecraft:oak_log",count:64}]}'
$full = 'if items block {0} container.3 minecraft:diamond[count=7] if items block {0} container.26 minecraft:oak_log[count=64]'
$around = { param($tag) "100 -60 2", "101 -60 2", "99 -60 2", "100 -60 3", "100 -60 1" | ForEach-Object { "execute if block $_ minecraft:chest " + ($full -f $_) + " run say $tag" } }
$clearAround = "100 -60 2", "101 -60 2", "99 -60 2", "100 -60 3", "100 -60 1" | ForEach-Object { "data merge block $_ {Items:[]}"; "setblock $_ minecraft:air" }

$log = Invoke-TestServer $d (@("difficulty peaceful", "gamerule spawn_mobs false", "forceload add 96 -16 128 16", "forceload add 0 0 15 15",
    "gp bot 100 -60 2 Alex", "gp bot 104 -60 6 Sam", "sleep:1",
    # A plain click opens the chest; only sneak + click with empty hands picks it up.
    "setblock 101 -60 2 $chest", "gp use Alex 101 -60 2", "execute if block 101 -60 2 minecraft:chest run say CARRY_PLAIN_CLICK_LEAVES_IT",
    "gp sneak Alex on", "item replace entity Alex weapon.mainhand with minecraft:stick", "gp use Alex 101 -60 2",
    "execute if block 101 -60 2 minecraft:chest run say CARRY_FULL_HANDS_LEAVE_IT", "clear Alex",
    "gp use Alex 101 -60 2", "execute if block 101 -60 2 minecraft:air unless entity @e[type=item] run say CARRY_PICKED_UP",
    "carry info Alex", "attribute Alex minecraft:movement_speed get",
    # Hands stay empty while carrying: an item put in the hand moves to another slot.
    "item replace entity Alex weapon.mainhand with minecraft:stick", "sleep:1",
    "execute unless items entity Alex weapon.mainhand * if items entity Alex container.* minecraft:stick run say CARRY_HANDS_KEPT_EMPTY", "clear Alex",
    # Put down somewhere else: contents intact, nothing spilled, speed back to normal.
    "gp use Alex 101 -61 3", ("execute if block 101 -60 3 minecraft:chest " + ($full -f "101 -60 3") + " unless entity @e[type=item] run say CARRY_PLACED_WITH_CONTENTS"),
    "carry info Alex", "attribute Alex minecraft:movement_speed get",
    # Dying puts the load down next to the body.
    "sleep:1", "gp use Alex 101 -60 3", "execute if block 101 -60 3 minecraft:air run say CARRY_PICKED_AGAIN", "kill Alex", "sleep:1") + (& $around "CARRY_DEATH_PUT_DOWN") + @(
    "execute unless entity @e[type=item] run say CARRY_DEATH_NOTHING_SPILLED", "gp respawn Alex", "sleep:1", "carry info Alex") + $clearAround + @(
    "tp Alex 100.5 -60 2.5", "gp sneak Alex on", "sleep:1",
    # A mob: picked up without dying, put down with its name.
    'summon minecraft:pig 101.5 -60 2.5 {NoAI:1b,CustomName:"Porky"}', "sleep:1", "gp interact Alex",
    "execute unless entity @e[type=pig] unless entity @e[type=item] run say CARRY_PIG_PICKED_UP", "carry info Alex",
    "sleep:1", "gp use Alex 101 -61 3", "execute if entity @e[type=pig,name=Porky,x=101.5,y=-60,z=3.5,distance=..1] run say CARRY_PIG_PUT_DOWN",
    "tp @e[type=pig] 0 -200 0", "sleep:1",
    # The deny list (beds) and plain blocks without a block entity.
    "setblock 101 -60 2 minecraft:stone", "gp use Alex 101 -60 2", "execute if block 101 -60 2 minecraft:stone run say CARRY_PLAIN_BLOCK_STAYS",
    "setblock 101 -60 2 minecraft:red_bed", "gp use Alex 101 -60 2", "execute if block 101 -60 2 minecraft:red_bed run say CARRY_DENIED_BLOCK_STAYS",
    "setblock 101 -60 2 minecraft:air",
    # Permissions: without carry.pickup.block, or without the node of one kind of block, nothing is picked up.
    "gp sneak Sam on", "setblock 105 -60 6 $chest", "perm player Sam deny carry.pickup.block", "gp use Sam 105 -60 6",
    "execute if block 105 -60 6 minecraft:chest run say CARRY_PERMISSION_DENIED",
    "perm player Sam clear carry.pickup.block", "perm player Sam deny carry.block.minecraft.chest", "gp use Sam 105 -60 6",
    "execute if block 105 -60 6 minecraft:chest run say CARRY_BLOCK_PERMISSION_DENIED",
    "setblock 105 -60 7 minecraft:barrel", "gp use Sam 105 -60 7", "execute if block 105 -60 7 minecraft:air run say CARRY_OTHER_BLOCKS_STILL_ALLOWED",
    "carry place Sam", "sleep:1", "carry info Sam",
    # Protection: a mod that cancels the click (the test mod's claim on chunk 0,0) keeps its blocks.
    "setblock 5 -60 5 $chest", "tp Alex 4.5 -60 5.5", "sleep:1", "gp use Alex 5 -60 5", "execute if block 5 -60 5 minecraft:chest run say CARRY_CLAIM_RESPECTED",
    "carry info Alex",
    # Why something can't be picked up, and reaching as far as the player can click.
    "gp bot 110 -60 6 Kim", "gp sneak Kim on", "sleep:3", "setblock 114 -60 6 $chest", "gp click Kim 114 -60 6",
    "execute if block 114 -60 6 minecraft:air run say CARRY_FAR_PICKED_UP", "carry clear Kim", "sleep:1",
    "setblock 111 -60 6 $chest", "item replace entity Kim weapon.offhand with minecraft:shield", "gp click Kim 111 -60 6",
    "execute if block 111 -60 6 minecraft:chest run say CARRY_OFF_HAND_LEAVES_IT", "clear Kim",
    "gamemode adventure Kim", "gp click Kim 111 -60 6", "gamemode survival Kim",
    "setblock 111 -60 6 minecraft:air", "say CARRY_LEVER", "setblock 111 -60 6 minecraft:lever[face=floor]", "gp click Kim 111 -60 6",
    "execute if block 111 -60 6 minecraft:lever[powered=true] run say CARRY_LEVER_WORKS", "say CARRY_LEVER_DONE", "setblock 111 -60 6 minecraft:air",
    "difficulty easy", "summon minecraft:husk 111.5 -60 6.5 {NoAI:1b}", "sleep:1", "gp interact Kim", "sleep:1", "kill @e[type=husk]", "difficulty peaceful",
    # A double chest moves one half at a time: each half keeps its own things, and they join up again.
    "tp Kim 110.5 -60 6.5 -90 0", "sleep:1",
    'setblock 111 -60 6 minecraft:chest[facing=west,type=right]{Items:[{Slot:3b,id:"minecraft:diamond",count:7}]}',
    'setblock 111 -60 7 minecraft:chest[facing=west,type=left]{Items:[{Slot:4b,id:"minecraft:emerald",count:5}]}', "gp click Kim 111 -60 6",
    "execute if block 111 -60 6 minecraft:air if block 111 -60 7 minecraft:chest[type=single] if items block 111 -60 7 container.4 minecraft:emerald[count=5] unless entity @e[type=item] run say CARRY_HALF_TAKEN",
    "gp sneak Kim off", "sleep:1", "gp use Kim 111 -61 6",
    "execute if block 111 -60 6 minecraft:chest[type=right] if block 111 -60 7 minecraft:chest[type=left] if items block 111 -60 6 container.3 minecraft:diamond[count=7] if items block 111 -60 7 container.4 minecraft:emerald[count=5] run say CARRY_HALVES_JOINED",
    # /carry place and /carry clear.
    "tp Alex 100.5 -60 2.5", "sleep:1", "setblock 101 -60 2 $chest", "gp use Alex 101 -60 2", "carry place Alex") + (& $around "CARRY_ADMIN_PLACE") + $clearAround + @(
    "setblock 101 -60 2 $chest", "sleep:1", "gp use Alex 101 -60 2", "carry clear Alex", "carry info Alex")) -Port 25631 -Jvm @("-Dcarry.logReplies=true")

Assert-Log $T $log "\[Server\] CARRY_PLAIN_CLICK_LEAVES_IT$" "a click without sneaking doesn't pick up"
Assert-Log $T $log "\[Server\] CARRY_FULL_HANDS_LEAVE_IT$" "a player holding an item doesn't pick up"
Assert-Log $T $log "\[Server\] CARRY_PICKED_UP$" "sneak + click with empty hands picks a chest up, and nothing spills"
Assert-Log $T $log "Alex carries a minecraft:chest with its contents" "/carry info shows the load"
Assert-Log $T $log "attribute Speed for entity Alex is 0\.085" "carrying slows the player (15% for a light chest)"
Assert-Log $T $log "\[Server\] CARRY_HANDS_KEPT_EMPTY$" "hands stay empty while carrying; the item moves to another slot"
Assert-Log $T $log "\[Server\] CARRY_PLACED_WITH_CONTENTS$" "the chest is put down with every stack in its slot"
Assert-Log $T $log "Alex carries nothing" "the player then carries nothing"
Assert-Log $T $log "attribute Speed for entity Alex is 0\.1000" "and walks at full speed again"
Assert-Log $T $log "\[Server\] CARRY_PICKED_AGAIN$" "it can be picked up again"
Assert-Log $T $log "\[Server\] CARRY_DEATH_PUT_DOWN$" "dying puts the chest down next to the body, contents intact"
Assert-Log $T $log "\[Server\] CARRY_DEATH_NOTHING_SPILLED$" "and spills nothing"
Assert-Log $T $log "\[Server\] CARRY_PIG_PICKED_UP$" "a pig is picked up without dying"
Assert-Log $T $log "Alex carries a minecraft:pig" "/carry info shows the pig"
Assert-Log $T $log "\[Server\] CARRY_PIG_PUT_DOWN$" "the pig is put down with its name"
Assert-Log $T $log "\[Server\] CARRY_PLAIN_BLOCK_STAYS$" "blocks without a block entity stay by default"
Assert-Log $T $log "\[Server\] CARRY_DENIED_BLOCK_STAYS$" "blocks on the deny list stay"
Assert-Log $T $log "\[Server\] CARRY_FAR_PICKED_UP$" "a chest 4 blocks away is picked up"
Assert-Log $T $log "\[Server\] CARRY_OFF_HAND_LEAVES_IT$" "a shield in the off hand stops it"
Assert-Log $T $log "\[Server\] CARRY_HALF_TAKEN$" "one half of a double chest is taken; the other stays, with its things"
Assert-Log $T $log "\[Server\] CARRY_HALVES_JOINED$" "put back beside it, the two are a double chest again with everything inside"
foreach ($why in "off_hand", "adventure", "hostile") { Assert-Log $T $log "to Kim: carry\.refused\.$why$" "and the player is told why: $why" }
foreach ($why in "plain_block", "this_block", "not_allowed") { Assert-Log $T $log "to (Alex|Sam): carry\.refused\.$why$" "and the player is told why: $why" }
$text = $log -join "`n"
Assert-True $T ($text -match "CARRY_LEVER_WORKS" -and ([regex]::Match($text, "(?s)CARRY_LEVER\b.*?CARRY_LEVER_DONE").Value -notmatch "carry\.refused")) "a lever still works while sneaking, with no message"
Assert-Log $T $log "\[Server\] CARRY_PERMISSION_DENIED$" "without carry.pickup.block nothing is picked up"
Assert-Log $T $log "\[Server\] CARRY_BLOCK_PERMISSION_DENIED$" "carry.block.minecraft.chest denies just chests"
Assert-Log $T $log "\[Server\] CARRY_OTHER_BLOCKS_STILL_ALLOWED$" "other blocks can still be carried"
Assert-Log $T $log "CLAIM denied use of block at 5, -60, 5" "the protection mod saw the click"
Assert-Log $T $log "\[Server\] CARRY_CLAIM_RESPECTED$" "a click cancelled by a protection mod picks nothing up"
Assert-Log $T $log "\[Server\] CARRY_ADMIN_PLACE$" "/carry place puts a player's load down"
Assert-Log $T $log "Deleted what 1 player carried" "/carry clear deletes a load"
Assert-NoLog $T $log "^(?!.*lost connection).*(Exception|left out|Unknown or incomplete|Incorrect argument)" "no errors, and every test command ran"

$script:Results | Format-Table -AutoSize -Wrap | Out-String -Width 200 | Write-Host
$failed = @($script:Results | Where-Object { $_.Result -ne "PASS" })
Set-Content (Join-Path $script:Work "carry.log") $log
if ($failed.Count) { Write-Host "$($failed.Count) of $($script:Results.Count) checks FAILED (log: tests\work\carry.log)"; exit 1 }
Write-Host "All $($script:Results.Count) checks passed"
