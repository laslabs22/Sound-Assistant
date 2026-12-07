# NatLyd

Android-app der skruer lyden længere ned end telefonens laveste lydtrin – fx så en lydbog i Biblo ikke er for høj i headsettet om natten. Løser samme problem som Samsungs *Sound Assistant*, men virker på alle Android-telefoner (Android 9+), uden root.

## Sådan virker den
Forsiden har tre store knapper: **100 %** (ingen dæmpning), **50 %** og **30 %**. Alt andet ligger under *Flere indstillinger*.

Appen lægger en lydeffekt (`DynamicsProcessing`) med negativ forstærkning på telefonens samlede lyd-output. Lyd fra alle apps (fx Biblo) bliver dermed afspillet ved fx 30 % af normal styrke, og telefonens egne lydknapper skalerer derfra.

- **Al lyd** (anbefalet): dæmper alt output. Virker med alle apps.
- **Kun apps der melder deres lyd**: dæmper kun afspillere, der giver besked til equalizer-apps. Mange apps gør ikke det.
- **Kun når hovedtelefoner er forbundet**: dæmpningen slår automatisk fra på højttaleren.
- **Kvik-indstillingsfelt** til at slå det til/fra fra notifikationspanelet.

## Installation
Hent `NatLyd.apk` fra udgivelsen *latest* under **Releases** i dette repo, åbn filen på telefonen og tillad installation fra ukendte kilder.

> Bemærk: APK'en signeres med en ny debug-nøgle ved hvert build, så for at opdatere skal den gamle version afinstalleres først.

## Byg selv
```
./gradlew assembleDebug
```
