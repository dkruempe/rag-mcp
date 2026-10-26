# Documents

Optionaler Host-Ordner für lokale PDFs/HTMLs. Docker Compose bindet ihn
schreibgeschützt ein:

```yaml
volumes:
  - kb-data:/data
  - ./documents:/documents:ro
```

Im Container sieht die Anwendung die Dateien unter `/documents`. Quellen
müssen deshalb mit dem Containerpfad registriert werden:

```yaml
- kind: PDF_DIR
  name: ibm-db2
  baseUri: /documents/ibm/db2
  licenseTag: IBM_COPYRIGHT
  configJson: '{"product":"db2","version":"11.5","lang":"en","recursive":true}'
```

Beispiel-Layout:

```text
documents/
└── ibm/
    ├── db2/*.pdf
    ├── cics/*.pdf
    ├── cobol/*.pdf
    └── zos/*.pdf
```

Der Ordner ist absichtlich nicht im Git-Index (nur diese README). IBM-Texte
sind urheberrechtlich geschützt und bleiben lokal.
