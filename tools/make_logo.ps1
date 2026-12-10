# Draws all of ZZubiRomer's artwork from one design (72 x 72 units):
#   an 8 x 8 map filling the whole tile, coloured like the ROM editor's tables (yellow at the bottom
#   left through orange, red and purple to blue at the top right), white axes, a light grey chip
#   marked "ZZ" (upper left), the Performance tab's helmet in red with a black visor (lower right),
#   and a white dyno curve with a black edge rising over both to an arrowhead.
# Writes:
#   tools/icon.svg                                          the design itself
#   app/src/main/res/drawable/ic_launcher_foreground.xml    launcher icon (the map runs on past the
#                                                           design to fill the whole 108 grid)
#   app/src/main/res/drawable/ic_launcher_monochrome.xml    one-colour version for Android's themed icons
#   app/src/main/res/drawable-nodpi/logo_<skin>.png         banner logos (icon + name), rendered with Edge
# Needs the Segoe UI Black font (standard on Windows) for the ZZ and the banner name.
param([switch]$NoBanners)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$root = Resolve-Path "$PSScriptRoot\.."
$enc = New-Object Text.UTF8Encoding $false
$inv = [Globalization.CultureInfo]::InvariantCulture
function Format-Num([double]$v) { [Math]::Round($v, 2).ToString($inv) }

# ---- the design ---------------------------------------------------------------------------------
# Map: 9-unit cells; the colour steps along the diagonal with a little unevenness, like a real table.
$pal = '#EFB443', '#EA9A3C', '#E5793A', '#DE5A35', '#D04A45', '#B95A72', '#9460A0', '#6E62C4', '#4A5BDC', '#3552E6'
$jit = 0, 1, 0, -1, 1, 0, 0, 1, -1, 0, 1, 0, 0, -1, 0, 1
function Get-Cells([int]$from, [int]$to) {
    foreach ($r in $from..$to) { foreach ($c in $from..$to) {
        $t = ((7 - $r) + $c) / 14 * 9 + $jit[((($r * 3 + $c) % 16) + 16) % 16] * 0.6
        $i = [Math]::Max(0, [Math]::Min(9, [Math]::Floor($t + 0.5)))
        [pscustomobject]@{ X = $c * 9; Y = $r * 9; Color = $pal[$i] } } }
}
$ticks = 22, 36, 50
$curve = 'M9,62 C26,60 30,40 38,30 S47.1,19.8 51.6,17.6'
$curveAbs = 'M9,62 C26,60 30,40 38,30 C46,20 47.1,19.8 51.6,17.6'   # S written out, for Android
$head = 'M57,15 L52.9,20.3 L50.3,14.9 Z'
# Chip, drawn in its own 40-unit box and placed with: translate(23.5,24) scale(1.38) translate(-20,-22)
$chipS = 1.38; $chipTx = 23.5 - 20 * $chipS; $chipTy = 24 - 22 * $chipS
$chipT = "translate($(Format-Num $chipTx),$(Format-Num $chipTy)) scale($chipS)"
$pins = 13.6, 17.6, 21.6, 25.6
# Helmet (AppIcons.Helmet, 24-unit grid)
$helmetT = 'translate(28.5,20) scale(1.5)'
$hull = 'M2.5,11.8 C2.5,6.4 6.3,2 10.9,2 C15,2 18.7,4 20.6,7 L21.6,8 L21.6,21.5 C21.6,22.1 21.1,22.3 20.5,22.15 L3.9,17 C3.3,16.4 2.6,14 2.5,11.8 Z'
$shell = 'M20.63,7.4 L9.4,7.3 C7.9,7.3 6.9,8.6 6.9,10 C6.9,11.3 7.7,12.3 9,12.8 C12.5,14.2 16.8,15.1 21.28,15.6 L21.6,19.6 L21.6,20.18 L2.9,14.57 C2.6,13.7 2.5,12.8 2.5,11.8 C2.5,6.4 6.3,2 10.9,2 C15,2 18.7,4 20.6,7 Z'
$hinge = 'M12.2,8.1 L9.4,8.1 C8.4,8.1 7.7,9 7.7,10 C7.7,11 8.3,11.7 9.3,12 L13.3,12.94 Z M8.6,10 A1,1 0 1 0 10.6,10 A1,1 0 1 0 8.6,10 Z M9.15,10 A0.45,0.45 0 1 0 10.05,10 A0.45,0.45 0 1 0 9.15,10 Z'
$lens = 'M13,8.1 L20.7,8.2 L21.21,14.8 C18.6,14.45 16.2,13.85 14.1,13.13 Z'
$band = 'M3.15,15.55 L21.6,21.08 L21.6,21.5 C21.6,22.1 21.1,22.3 20.5,22.15 L3.9,17 C3.5,16.6 3.3,16.1 3.15,15.55 Z'
$shine = 'M5,6.5 C6.5,4.3 8.6,3 11,2.8'
$glint = 'M14.5,9 L19.6,9.1'
function Get-RectPath([double]$x, [double]$y, [double]$w, [double]$h) { [string]::Format($inv, 'M{0},{1}h{2}v{3}h-{2}z', $x, $y, $w, $h) }
$pinPath = ($pins | ForEach-Object { (Get-RectPath $_ 12 1.6 3) + ' ' + (Get-RectPath $_ 29 1.6 3) + ' ' + (Get-RectPath 10 ($_ + 2) 3 1.6) + ' ' + (Get-RectPath 27 ($_ + 2) 3 1.6) }) -join ' '
$tickPath = ($ticks | ForEach-Object { (Get-RectPath ($_ - 0.6) 63 1.2 3) + ' ' + (Get-RectPath 5 ($_ - 0.6) 3 1.2) }) -join ' '
function Get-RoundRectPath([double]$x, [double]$y, [double]$w, [double]$h, [double]$r) {
    [string]::Format($inv, 'M{0},{1}h{2}a{4},{4} 0 0 1 {4},{4}v{3}a{4},{4} 0 0 1 -{4},{4}h-{2}a{4},{4} 0 0 1 -{4},-{4}v-{3}a{4},{4} 0 0 1 {4},-{4}z',
        $x + $r, $y, $w - 2 * $r, $h - 2 * $r, $r) }
$chipBase = Get-RoundRectPath 9.5 11.5 21 21 3
$chipBody = Get-RoundRectPath 13.5 15.5 13 13 1.8
$chipDie = Get-RoundRectPath 14.5 16.5 11 11 1.3

# "ZZ" on the chip, as outlines (Segoe UI Black italic), so it doesn't depend on a font on the phone.
function Get-TextPath([string]$text, [double]$cx, [double]$cy, [double]$height, [double]$maxWidth) {
    $fam = New-Object Drawing.FontFamily 'Segoe UI Black'
    $gp = New-Object Drawing.Drawing2D.GraphicsPath
    $gp.AddString($text, $fam, [int][Drawing.FontStyle]::Italic, 100, (New-Object Drawing.PointF 0, 0), [Drawing.StringFormat]::GenericTypographic)
    $b = $gp.GetBounds(); $k = [Math]::Min($height / $b.Height, $maxWidth / $b.Width)
    $m = New-Object Drawing.Drawing2D.Matrix
    $m.Translate($cx, $cy); $m.Scale($k, $k); $m.Translate(-($b.X + $b.Width / 2), -($b.Y + $b.Height / 2))
    $gp.Transform($m)
    $pts = $gp.PathPoints; $types = $gp.PathTypes; $sb = New-Object Text.StringBuilder
    for ($i = 0; $i -lt $pts.Length; $i++) {
        $t = $types[$i] -band 7; $p = "$(Format-Num $pts[$i].X),$(Format-Num $pts[$i].Y)"
        if ($t -eq 0) { [void]$sb.Append("M$p ") }
        elseif ($t -eq 1) { [void]$sb.Append("L$p ") }
        else {
            [void]$sb.Append("C$p $(Format-Num $pts[$i+1].X),$(Format-Num $pts[$i+1].Y) $(Format-Num $pts[$i+2].X),$(Format-Num $pts[$i+2].Y) ")
            $i += 2
        }
        if ($types[$i] -band 0x80) { [void]$sb.Append('Z ') }
    }
    $gp.Dispose(); $fam.Dispose(); $m.Dispose()
    $sb.ToString().Trim()
}
$zz = Get-TextPath 'ZZ' 20 22 5.6 9.4

# ---- tools/icon.svg ------------------------------------------------------------------------------
$svg = New-Object Text.StringBuilder
[void]$svg.AppendLine('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 72 72" width="512" height="512">')
[void]$svg.AppendLine('<defs><clipPath id="tile"><rect width="72" height="72" rx="14"/></clipPath></defs>')
[void]$svg.AppendLine('<g clip-path="url(#tile)">')
foreach ($c in (Get-Cells 0 7)) { [void]$svg.AppendLine("<rect x=""$($c.X)"" y=""$($c.Y)"" width=""9"" height=""9"" fill=""$($c.Color)"" stroke=""#7A3A20"" stroke-opacity=""0.35"" stroke-width=""0.4""/>") }
[void]$svg.AppendLine('</g>')
[void]$svg.AppendLine('<polyline points="8,8 8,64 64,64" fill="none" stroke="#FFFFFF" stroke-width="1.3"/>')
[void]$svg.AppendLine("<path d=""$tickPath"" fill=""#FFFFFF""/>")
[void]$svg.AppendLine("<g transform=""$chipT"">")
[void]$svg.AppendLine("<path d=""$chipBase"" fill=""#111111""/>")
[void]$svg.AppendLine("<path d=""$pinPath"" fill=""#9AA0A6""/>")
[void]$svg.AppendLine("<path d=""$chipBody"" fill=""#C8CCD1""/>")
[void]$svg.AppendLine("<path d=""$chipDie"" fill=""#D5D8DC"" stroke=""#B3B8BE"" stroke-width=""0.5""/>")
[void]$svg.AppendLine("<path d=""$zz"" fill=""#26292E""/>")
[void]$svg.AppendLine('</g>')
[void]$svg.AppendLine("<g transform=""$helmetT"">")
[void]$svg.AppendLine("<path d=""$hull"" fill=""#111111"" stroke=""#111111"" stroke-width=""1.6"" stroke-linejoin=""round""/>")
[void]$svg.AppendLine("<path d=""$shell"" fill=""#E10600""/>")
[void]$svg.AppendLine("<path d=""$hinge"" fill=""#E10600"" fill-rule=""evenodd""/>")
[void]$svg.AppendLine("<path d=""$lens"" fill=""#0A0A0A""/>")
[void]$svg.AppendLine("<path d=""$glint"" stroke=""#FFFFFF"" stroke-width=""0.45"" stroke-linecap=""round"" stroke-opacity=""0.55"" fill=""none""/>")
[void]$svg.AppendLine("<path d=""$band"" fill=""#E10600""/>")
[void]$svg.AppendLine("<path d=""$shine"" fill=""none"" stroke=""#FF8A80"" stroke-width=""0.6"" stroke-linecap=""round""/>")
[void]$svg.AppendLine('</g>')
[void]$svg.AppendLine("<path d=""$curve"" fill=""none"" stroke=""#111111"" stroke-width=""5"" stroke-linecap=""round""/>")
[void]$svg.AppendLine("<path d=""$head"" fill=""#111111"" stroke=""#111111"" stroke-width=""2.4"" stroke-linejoin=""round""/>")
[void]$svg.AppendLine("<path d=""$curve"" fill=""none"" stroke=""#FFFFFF"" stroke-width=""3"" stroke-linecap=""round""/>")
[void]$svg.AppendLine("<path d=""$head"" fill=""#FFFFFF"" stroke=""#FFFFFF"" stroke-width=""0.6"" stroke-linejoin=""round""/>")
[void]$svg.AppendLine('</svg>')
$svgPath = Join-Path $root 'tools\icon.svg'
[IO.File]::WriteAllText($svgPath, $svg.ToString(), $enc)

# ---- launcher icon (Android vector, 108 x 108 with the design in the middle 72) ----------------
function Format-VPath([string]$d, [string]$attrs) { "    <path android:pathData=""$d"" $attrs />" }
$chipGroup = "android:translateX=""$(Format-Num $chipTx)"" android:translateY=""$(Format-Num $chipTy)"" android:scaleX=""$chipS"" android:scaleY=""$chipS"""
$helmetGroup = 'android:translateX="28.5" android:translateY="20" android:scaleX="1.5" android:scaleY="1.5"'
$fg = New-Object Text.StringBuilder
[void]$fg.AppendLine('<?xml version="1.0" encoding="utf-8"?>')
[void]$fg.AppendLine('<!-- Generated by tools/make_logo.ps1 from the design in tools/icon.svg. Don''t edit by hand. -->')
[void]$fg.AppendLine('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">')
[void]$fg.AppendLine('  <group android:translateX="18" android:translateY="18">')
# the map continues past the design (cells -2..9) so it fills whatever shape the launcher cuts
foreach ($g in ((Get-Cells -2 9) | Group-Object Color)) {
    $d = ($g.Group | ForEach-Object { Get-RectPath $_.X $_.Y 9 9 }) -join ' '
    [void]$fg.AppendLine((Format-VPath $d "android:fillColor=""$($g.Name)"" android:strokeColor=""#7A3A20"" android:strokeAlpha=""0.35"" android:strokeWidth=""0.4"""))
}
[void]$fg.AppendLine((Format-VPath 'M8,8 L8,64 L64,64' 'android:strokeColor="#FFFFFF" android:strokeWidth="1.3"'))
[void]$fg.AppendLine((Format-VPath $tickPath 'android:fillColor="#FFFFFF"'))
[void]$fg.AppendLine("    <group $chipGroup>")
[void]$fg.AppendLine('  ' + (Format-VPath $chipBase 'android:fillColor="#111111"'))
[void]$fg.AppendLine('  ' + (Format-VPath $pinPath 'android:fillColor="#9AA0A6"'))
[void]$fg.AppendLine('  ' + (Format-VPath $chipBody 'android:fillColor="#C8CCD1"'))
[void]$fg.AppendLine('  ' + (Format-VPath $chipDie 'android:fillColor="#D5D8DC" android:strokeColor="#B3B8BE" android:strokeWidth="0.5"'))
[void]$fg.AppendLine('  ' + (Format-VPath $zz 'android:fillColor="#26292E"'))
[void]$fg.AppendLine('    </group>')
[void]$fg.AppendLine("    <group $helmetGroup>")
[void]$fg.AppendLine('  ' + (Format-VPath $hull 'android:fillColor="#111111" android:strokeColor="#111111" android:strokeWidth="1.6" android:strokeLineJoin="round"'))
[void]$fg.AppendLine('  ' + (Format-VPath $shell 'android:fillColor="#E10600"'))
[void]$fg.AppendLine('  ' + (Format-VPath $hinge 'android:fillColor="#E10600" android:fillType="evenOdd"'))
[void]$fg.AppendLine('  ' + (Format-VPath $lens 'android:fillColor="#0A0A0A"'))
[void]$fg.AppendLine('  ' + (Format-VPath $glint 'android:strokeColor="#FFFFFF" android:strokeAlpha="0.55" android:strokeWidth="0.45" android:strokeLineCap="round"'))
[void]$fg.AppendLine('  ' + (Format-VPath $band 'android:fillColor="#E10600"'))
[void]$fg.AppendLine('  ' + (Format-VPath $shine 'android:strokeColor="#FF8A80" android:strokeWidth="0.6" android:strokeLineCap="round"'))
[void]$fg.AppendLine('    </group>')
[void]$fg.AppendLine((Format-VPath $curveAbs 'android:strokeColor="#111111" android:strokeWidth="5" android:strokeLineCap="round"'))
[void]$fg.AppendLine((Format-VPath $head 'android:fillColor="#111111" android:strokeColor="#111111" android:strokeWidth="2.4" android:strokeLineJoin="round"'))
[void]$fg.AppendLine((Format-VPath $curveAbs 'android:strokeColor="#FFFFFF" android:strokeWidth="3" android:strokeLineCap="round"'))
[void]$fg.AppendLine((Format-VPath $head 'android:fillColor="#FFFFFF" android:strokeColor="#FFFFFF" android:strokeWidth="0.6" android:strokeLineJoin="round"'))
[void]$fg.AppendLine('  </group>')
[void]$fg.AppendLine('</vector>')
[IO.File]::WriteAllText((Join-Path $root 'app\src\main\res\drawable\ic_launcher_foreground.xml'), $fg.ToString(), $enc)

# ---- themed (one-colour) icon: axes, chip with ZZ cut out, helmet with the visor cut out, curve --
$mono = New-Object Text.StringBuilder
[void]$mono.AppendLine('<?xml version="1.0" encoding="utf-8"?>')
[void]$mono.AppendLine('<!-- Generated by tools/make_logo.ps1. One colour, for Android''s themed icons: no map, the chip and helmet as solid shapes. -->')
[void]$mono.AppendLine('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">')
[void]$mono.AppendLine('  <group android:translateX="18" android:translateY="18">')
[void]$mono.AppendLine((Format-VPath 'M8,8 L8,64 L64,64' 'android:strokeColor="#FFFFFFFF" android:strokeWidth="1.6"'))
[void]$mono.AppendLine("    <group $chipGroup>")
[void]$mono.AppendLine('  ' + (Format-VPath $pinPath 'android:fillColor="#FFFFFFFF"'))
[void]$mono.AppendLine('  ' + (Format-VPath "$chipBody $zz" 'android:fillColor="#FFFFFFFF" android:fillType="evenOdd"'))
[void]$mono.AppendLine('    </group>')
[void]$mono.AppendLine("    <group $helmetGroup>")
[void]$mono.AppendLine('  ' + (Format-VPath "$hull $lens" 'android:fillColor="#FFFFFFFF" android:fillType="evenOdd"'))
[void]$mono.AppendLine('    </group>')
[void]$mono.AppendLine((Format-VPath $curveAbs 'android:strokeColor="#FFFFFFFF" android:strokeWidth="3" android:strokeLineCap="round"'))
[void]$mono.AppendLine((Format-VPath $head 'android:fillColor="#FFFFFFFF" android:strokeColor="#FFFFFFFF" android:strokeWidth="0.6" android:strokeLineJoin="round"'))
[void]$mono.AppendLine('  </group>')
[void]$mono.AppendLine('</vector>')
[IO.File]::WriteAllText((Join-Path $root 'app\src\main\res\drawable\ic_launcher_monochrome.xml'), $mono.ToString(), $enc)

if ($NoBanners) { 'Icons written'; return }

# ---- banners: render icon.svg with Edge, then add the name in each skin's colours ---------------
$edge = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
$tmp = Join-Path $env:TEMP ('zzlogo_' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $tmp | Out-Null
$html = Join-Path $tmp 'icon.html'
[IO.File]::WriteAllText($html, '<html><body style="margin:0;background:transparent">' + $svg.ToString().Replace('width="512" height="512"', 'width="512" height="512" style="display:block"') + '</body></html>', $enc)
$png = Join-Path $tmp 'icon.png'
$ErrorActionPreference = 'Continue'   # Edge reports progress on stderr
& $edge --headless=new --disable-gpu --hide-scrollbars --default-background-color=00000000 --user-data-dir="$tmp\profile" --window-size=512,512 --screenshot="$png" ([Uri]$html).AbsoluteUri 2>$null | Out-Null
$ErrorActionPreference = 'Stop'
for ($i = 0; $i -lt 20 -and -not (Test-Path $png); $i++) { Start-Sleep -Milliseconds 300 }
if (-not (Test-Path $png)) { throw 'Edge did not render the icon' }

Add-Type -AssemblyName System.Drawing
$skins = @(
    @{ n = 'default'; fill = 0x77A6F9; edge = 0x1F3A9E; dim = $false },
    @{ n = 'subaru';  fill = 0x8FB3EF; edge = 0x0B1A3A; dim = $false },
    @{ n = 'wrx';     fill = 0xF2B705; edge = 0x0A1C45; dim = $false },
    @{ n = 'sti';     fill = 0xE4002B; edge = 0x1B1B1E; dim = $false },
    @{ n = 'night';   fill = 0xB86A22; edge = 0x3A200A; dim = $true }
)
$icon = [Drawing.Image]::FromFile($png)
try {
    foreach ($s in $skins) {
        $bmp = New-Object Drawing.Bitmap 997, 135, ([Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $g = [Drawing.Graphics]::FromImage($bmp)
        $g.SmoothingMode = 'AntiAlias'; $g.InterpolationMode = 'HighQualityBicubic'; $g.Clear([Drawing.Color]::Transparent)
        $ia = New-Object Drawing.Imaging.ImageAttributes
        if ($s.dim) { $cm = New-Object Drawing.Imaging.ColorMatrix; $cm.Matrix33 = 0.6; $ia.SetColorMatrix($cm) }
        $g.DrawImage($icon, (New-Object Drawing.Rectangle 4, 4, 127, 127), 0, 0, $icon.Width, $icon.Height, 'Pixel', $ia)
        $fam = New-Object Drawing.FontFamily 'Segoe UI Black'
        $text = New-Object Drawing.Drawing2D.GraphicsPath
        $text.AddString('ZZubiRomer', $fam, [int][Drawing.FontStyle]::Italic, 112, (New-Object Drawing.PointF 0, 0), [Drawing.StringFormat]::GenericTypographic)
        $b = $text.GetBounds(); $k = [Math]::Min(820 / $b.Width, 96 / $b.Height)
        $m = New-Object Drawing.Drawing2D.Matrix; $m.Translate(158, 67.5); $m.Scale($k, $k); $m.Translate(-$b.X, -$b.Y - $b.Height / 2); $text.Transform($m)
        $ea = if ($s.dim) { 170 } else { 255 }; $fa = if ($s.dim) { 200 } else { 255 }
        $pen = New-Object Drawing.Pen ([Drawing.Color]::FromArgb($ea, ($s.edge -shr 16) -band 255, ($s.edge -shr 8) -band 255, $s.edge -band 255)), 7
        $pen.LineJoin = 'Round'; $g.DrawPath($pen, $text)
        $br = New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb($fa, ($s.fill -shr 16) -band 255, ($s.fill -shr 8) -band 255, $s.fill -band 255))
        $g.FillPath($br, $text)
        $bmp.Save((Join-Path $root "app\src\main\res\drawable-nodpi\logo_$($s.n).png"), [Drawing.Imaging.ImageFormat]::Png)
        $pen.Dispose(); $br.Dispose(); $text.Dispose(); $fam.Dispose(); $g.Dispose(); $bmp.Dispose()
    }
} finally { $icon.Dispose() }
Copy-Item $png (Join-Path $root 'tools\icon.png') -Force
Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
'Icons and banners written'
