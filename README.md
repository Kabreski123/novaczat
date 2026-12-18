# Nova Chat – aplikacja na Androida

Nova Chat to SimpleX Chat z własną nazwą i **wyłącznie Twoimi serwerami** (NAS + VPS).
Szyfrowanie end-to-end zostaje bez zmian. Wiadomości, pliki, głosówki i połączenia idą tylko przez Twoje serwery.

To repozytorium nie zawiera kodu SimpleX – GitHub Actions pobiera go sam (wersja w `nova/config.env`),
podmienia serwery i nazwę skryptem `nova/apply.py` i buduje podpisany plik APK.

## Co się zmienia względem SimpleX
- nazwa aplikacji „Nova Chat”, pakiet `net.nexoriax.novachat` (instaluje się obok SimpleX, nie koliduje),
- jedyne serwery wiadomości (SMP) i plików (XFTP): Twoje – serwery SimpleX i Flux są usunięte,
- serwery do połączeń głosowych/wideo (TURN/STUN): Twoje,
- powiadomienia na Androidzie: usługa w tle (bez Google/Firebase) – tak jest domyślnie.

Ikona, kolory i teksty wewnątrz aplikacji są na razie z SimpleX (do zmiany w kolejnym kroku).

## Krok 1 – repozytorium na GitHubie
1. Załóż konto na github.com (jeśli nie masz).
2. **New repository** → nazwa `novachat` → **Public** (darmowe, bez limitu minut; dane serwerów są w sekretach, nie w kodzie).
3. **Add file → Upload files** → przeciągnij **całą zawartość** tej paczki (folder `nova`, folder `.github`, ten `README.md`) → **Commit changes**.
   Folder `.github` jest ukryty w Windows – włącz „Pokaż ukryte elementy” w Eksploratorze.

## Krok 2 – klucz do podpisywania aplikacji (raz, na zawsze)
W PowerShell (keytool jest w Android Studio, np. `C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe`):

```powershell
& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore novachat.jks -alias novachat -keyalg RSA -keysize 4096 -validity 36500
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\novachat.jks")) | Set-Clipboard
```

Druga linia kopiuje klucz (jako tekst) do schowka.
**Zachowaj `novachat.jks` i hasło w bezpiecznym miejscu** – bez nich nie zrobisz aktualizacji aplikacji u ludzi.

## Krok 3 – sekrety (Settings → Secrets and variables → Actions → New repository secret)

| Nazwa | Co wpisać |
|---|---|
| `NOVA_SMP_SERVERS` | adresy SMP, każdy w osobnej linii (najpierw NAS, potem VPS) |
| `NOVA_XFTP_SERVERS` | adresy XFTP, każdy w osobnej linii – **z portem `:5443`** |
| `NOVA_ICE_SERVERS` | serwery połączeń, np. `turn:UZYTKOWNIK:HASLO@turn.nexoriax.net:3478?transport=udp` (opcjonalnie) |
| `NOVA_KEYSTORE_BASE64` | tekst ze schowka z kroku 2 |
| `NOVA_KEYSTORE_PASSWORD` | hasło keystore z kroku 2 |
| `NOVA_KEY_ALIAS` | `novachat` |
| `NOVA_KEY_PASSWORD` | hasło klucza (zwykle to samo co keystore) |

Przykład `NOVA_SMP_SERVERS`:
```
smp://ODCISK_NAS=:HASLO@smp-home.nexoriax.net
smp://ODCISK_VPS=:HASLO@smp.nexoriax.net
```
Przykład `NOVA_XFTP_SERVERS`:
```
xftp://ODCISK_NAS=@xftp-home.nexoriax.net:5443
xftp://ODCISK_VPS=@xftp.nexoriax.net:5443
```
Adresy bierzesz z logów: `docker logs novachat-smp | grep "Server address"` (NAS) i analogicznie na VPS.
Hasło po dwukropku to `SMP_PASS` z `.env` – bez niego aplikacja nie założy rozmów na Twoim serwerze.

## Krok 4 – budowanie
**Actions** → „Nova Chat – Android APK” → **Run workflow**.
- etap „Rdzeń” – za pierwszym razem kilka godzin (to normalne, kompiluje się szyfrowanie i protokół),
- etap „Aplikacja” – ok. 15 minut.

Gotowy plik: na dole strony uruchomienia, w sekcji **Artifacts** → `NovaChat-APK` (zip z plikiem `NovaChat-x.y.z.apk`).

## Krok 5 – instalacja
Wyślij `NovaChat-x.y.z.apk` na telefon i zainstaluj (zgoda na instalację z nieznanych źródeł).
Telefon musi mieć 64-bitowy procesor ARM (praktycznie każdy z ostatnich lat).

## Aktualizacja do nowszej wersji SimpleX
Zmień `SIMPLEX_REF` w `nova/config.env` na nowy tag (np. `v7.2.0`) i uruchom budowanie ponownie.
Jeśli SimpleX zmienił pliki, które podmieniamy, `apply.py` zatrzyma budowanie z czytelnym błędem.

## Licencja
SimpleX Chat jest na licencji AGPL-3.0. Nova Chat to jego modyfikacja – to repozytorium (publiczne)
razem z kodem SimpleX w wersji `SIMPLEX_REF` stanowi kod źródłowy aplikacji.
