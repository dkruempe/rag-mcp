# Admin-Anmeldung

## 1. Allgemeine Informationen
- **Name:** "Sign in" / Admin console
- **Zweck (beobachtet):** Zugang zur Administrationskonsole mit Benutzername/Passwort.
- **Erreichbarkeit:** `/admin`, Nav-Link "Admin" (nur wenn Administration aktiviert ist),
  automatische Umleitung bei geschützten Admin-URLs.
- **Erwartete Zielgruppe:** Betreiber.
- **Tatsächlich beobachtete Funktionalität:**
  - Karte mit Brand, Eyebrow "RESTRICTED AREA", H1 "Sign in".
  - Benutzername (vorbelegt mit "admin"), Passwort, Button "Sign in".
  - Pflichtfeldmarkierung `*`.
  - Fehlermeldung bei falschem Passwort: "× Sign-in failed / Invalid username or password."
  - Hinweis "Session authentication and CSRF remain server-side. Repeated failures are
    rate-limited."
  - Nach Login Weiterleitung auf `/admin` (Übersicht).
  - Nach Logout Umleitung auf `/admin/login?next=%2Fadmin`.

## 2. Erster Eindruck
- **Verständlichkeit:** Sehr klar; keine Ablenkung, ein Zweck, ein Formular.
- **Visuelle Hierarchie:** Karte zentriert, H1 prominent, Felder klar beschriftet.
- **Orientierung:** "RESTRICTED AREA" und die Karte machen den Kontext eindeutig.
- **Informationsdichte:** Angemessen; viel ungenutzte Fläche unter der Karte.
- **Intuitivität:** Sofort bedienbar; Benutzername ist vorbelegt.

## 3. Was funktioniert gut?
- **Klare Fehlermeldung** ("Invalid username or password.") mit Icon und ohne Preisgabe, ob der
  Benutzer existiert.
- **Sicherheitshinweis** zu Session/CSRF/Rate-Limit ist sichtbar – ungewöhnlich transparent.
- **Fokus** liegt beim Laden auf dem Benutzernamenfeld.
- **Kontrast und Lesbarkeit** in Light und Dark gut (`../shots/58-login-light.png`).
- **Sinnvolle Weiterleitung** nach Logout.

## 4. Was funktioniert nicht?
- **Deep-Link-Ziel geht verloren:** Wer `/admin/sources/1607` aufruft, landet auf
  `/admin/login` **ohne** `next`-Parameter und nach dem Login auf `/admin` (Übersicht), nicht auf
  der gewünschten Seite. Beim Logout wird `next` dagegen korrekt gesetzt.
- **Kein Hinweis, wie das Passwort gesetzt wird.** Bei deaktivierter Administration sagt die
  Seite immerhin, welche Umgebungsvariable nötig ist (siehe SCREEN-19); hier fehlt jeder
  Hinweis für den Fall "Passwort vergessen/nie gesetzt".
- **Redundante Branding-Zeile:** "kb / Admin console / local knowledge base" wiederholt den
  Header und belegt die halbe Karte.
- **Kein "Passwort anzeigen"-Schalter** – bei langen generierten Passwörtern unpraktisch.
- **Keine Info zur Sitzungsdauer** (wann läuft die Sitzung ab?).

## 5. Unklare Funktionalität
- **Benutzername fest "admin"?** Das Feld ist editierbar, aber vorbelegt. Ob andere Benutzer
  existieren, ist nicht erkennbar.
- **Rate-Limit:** Schwellwert und Sperrdauer werden nicht genannt.
- **Rolle/Rechte:** Es gibt keine Rollenauswahl; unklar, ob es mehrere Rechteebenen gibt.

## 6. Workflow-Analyse
- **Einstieg:** Nav "Admin" oder direkte URL.
- **Erwarteter nächster Schritt:** Anmelden → gewünschte Admin-Seite.
- **Tatsächlicher Ablauf:** Anmelden → Übersicht → erneut zur Zielseite navigieren.
- **Unnötige Schritte:** Der zusätzliche Navigationsschritt nach Deep-Link-Login.
- **Fehlende Schritte:** Rückkehr zur ursprünglich aufgerufenen Admin-Seite.
- **Abbruchmöglichkeiten:** Nav zurück in die KB, Zurück-Taste.
- **Feedback und Ergebnis:** Fehler und Erfolg sind eindeutig; kein Ladeindikator während des
  Login-Requests beobachtet (die Seite wechselte zügig).

## 7. UX/UI-Probleme
1. **Karte zu branding-lastig**, dadurch wenig Platz für Hilfe.
2. **Kein Passwort-Sichtbarkeitsschalter.**
3. **Kein "Zurück zur Wissensdatenbank"** innerhalb der Karte (nur über die Hauptnav).
4. **Deep-Link-Verlust** (siehe 4.).
5. **Viel Leerraum** unter der Karte – ungenutzt für Hilfe/Status.

## 8. Ungenutzte Potenziale
- **Kontext in der Karte:** "Sie öffnen: Sources → clean-code" bei Deep-Links.
- **Sitzungsinfo** nach Login ("angemeldet bis …").
- **Zwei-Faktor/Token** für exponierten Betrieb (nur falls vorgesehen).
- **Hilfe-Link** "Passwort zurücksetzen" mit Verweis auf die Konfiguration.

## 9. Konkrete Verbesserungsvorschläge

| Ist-Zustand | Problem | Verbesserung | Erwarteter Nutzen | Priorität |
|---|---|---|---|---|
| `next` fehlt bei Deep-Link | Ziel verloren | `next` auch bei direkter Admin-URL setzen | weniger Klicks | P2 |
| kein Passwort-Toggle | Tippfehler | Auge-Icon zum Einblenden | Bedienkomfort | P3 |
| Branding-Zeile doppelt | Platzverlust | reduzieren, Hilfebereich ergänzen | Fokus | P3 |
| kein Hinweis bei fehlendem Passwort | Aussperrung | Hinweis auf Konfiguration im Fehlerfall | Selbsthilfe | P3 |

## 10. QA-Bewertung

| Dimension | Note | Begründung |
|---|---:|---|
| Funktionalität | 8/10 | Login, Fehler, Logout funktionieren; Deep-Link-Ziel geht verloren. |
| Verständlichkeit | 9/10 | Eindeutig und knapp. |
| Usability | 7/10 | Schnell bedienbar; kein Passwort-Toggle, Zielverlust. |
| Visuelles Design | 8/10 | Klar und ruhig; Branding-Dopplung. |
| Fehlerbehandlung | 9/10 | Präzise, sichere Fehlermeldung. |
| **Gesamtqualität** | **8,2/10** | Solide, sichere Anmeldung mit einem kleinen Navigationsdefizit. |

## 11. Offene Fragen
- Gibt es weitere Benutzer/Rollen?
- Wie lange gilt eine Sitzung?
- Ist das Rate-Limit pro IP oder pro Benutzer?

## 12. Screenshots und Belege
- `../shots/37-admin-login.png` – Anmeldung (Dark).
- `../shots/58-login-light.png` – Anmeldung (Light).
- `../shots/38-admin-login-error.png` – Fehlermeldung.
- `../shots/56-signout.png` – Zustand nach Logout mit `next`-Parameter.
