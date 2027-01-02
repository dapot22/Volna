$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Force lib | Out-Null
$m='https://repo.maven.apache.org/maven2'
$p='https://repo.purpurmc.org/snapshots'
$urls=@{
 guava="$m/com/google/guava/guava/33.4.8-jre/guava-33.4.8-jre.jar"
 annotations="$m/org/jetbrains/annotations/26.0.2/annotations-26.0.2.jar"
 pv='https://cdn.modrinth.com/data/1bZhdhsH/versions/7lvSkWKW/PlasmoVoice-Paper-2.2.2.jar'
 purpur="$p/org/purpurmc/purpur/purpur-api/26.3.build.2662-stable/purpur-api-26.3.build.2662-stable.jar"
 radio='https://api.modrinth.com/maven/maven/modrinth/yHhhTq8X/O1ZetHpo/yHhhTq8X-O1ZetHpo.jar'
 chat="$p/net/md-5/bungeecord-chat/1.21-R0.2-deprecated+build.21/bungeecord-chat-1.21-R0.2-deprecated+build.21.jar"
 gson="$m/com/google/code/gson/gson/2.13.2/gson-2.13.2.jar"
 adventure="$m/net/kyori/adventure-api/5.2.0/adventure-api-5.2.0.jar"
 key="$m/net/kyori/adventure-key/5.2.0/adventure-key-5.2.0.jar"
 exam="$m/net/kyori/examination-api/1.3.0/examination-api-1.3.0.jar"
}
$hashes=Get-Content hashes.json -Raw | ConvertFrom-Json
foreach($name in $urls.Keys){
 $file="lib/$name.jar"
 if(!(Test-Path $file)){Invoke-WebRequest -UseBasicParsing -Uri $urls[$name] -OutFile $file}
 if((Get-FileHash $file).Hash -ne $hashes.$name){throw "Checksum mismatch $name"}
}
javac -encoding UTF-8 --release 25 -cp "lib/*" -d classes2 Personal.java Transport.java Pocket.java PocketAudio.java Station.java Volna.java Endpoint.java Wav.java
if($LASTEXITCODE){throw 'Compile error'}
jar cf Volna-3.2.0.jar -C classes2 . -C resources .
if($LASTEXITCODE){throw 'JAR error'}
javac -encoding UTF-8 -cp "Volna-3.2.0.jar;lib/gson.jar" -d tests Smoke.java
if($LASTEXITCODE){throw 'Test compile error'}
java -ea -cp "Volna-3.2.0.jar;lib/gson.jar;tests" volna.Smoke
if($LASTEXITCODE){throw 'Test error'}
