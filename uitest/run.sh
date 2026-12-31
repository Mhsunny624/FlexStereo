set -x
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
i=0; for s in "Blue Harbour|Mina Vale|Tidelines|0x1E5FA8" "Copper Rain|Mina Vale|Tidelines|0x1E5FA8" "Night Ferry|Orchid Static|Low Orbit|0xB0452C" "Paper Lanterns|Orchid Static|Low Orbit|0xB0452C" "Zero Gravity Tea With A Very Long Title That Must Shorten|Sol Kade|Zenith|0x6A3FA0"; do
 IFS='|' read t a b col <<< "$s"; i=$((i+1))
 ffmpeg -v error -y -f lavfi -i "color=$col:s=600x600,drawbox=x=150:y=150:w=300:h=300:color=white@0.4:t=fill" -frames:v 1 c.jpg
 ffmpeg -v error -y -f lavfi -i "aevalsrc='0.6*sin(2*PI*220*t)*(0.3+0.7*abs(sin(t/7)))|0.6*sin(2*PI*330*t)*(0.3+0.7*abs(sin(t/7)))':s=44100:d=90" -i c.jpg -map 0 -map 1 -c:a libmp3lame -c:v copy -id3v2_version 3 -disposition:v attached_pic -metadata title="$t" -metadata artist="$a" -metadata album="$b" "s$i.mp3"
 adb push "s$i.mp3" /sdcard/Music/
done
ffmpeg -v error -y -f lavfi -i "sine=440:d=20" -metadata title="No Cover" plain.m4a; adb push plain.m4a /sdcard/Music/
adb shell content call --method scan_volume --uri content://media --arg external_primary; sleep 5
cp c.jpg art.jpg; python3 uitest/ui.py; R=$?
adb logcat -d | grep -E "AndroidRuntime: |FATAL|lexstereo" | grep -vE "uiautomator|RuntimeInit|boot image|leak|Calling main|Shutting" | tail -80 > shots/log.txt
exit $R
