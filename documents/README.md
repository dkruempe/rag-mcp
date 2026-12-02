# Documents

Optional host folder for local PDFs/HTMLs. Docker Compose mounts it
read-only:

```yaml
volumes:
  - kb-data:/data
  - ./documents:/documents:ro
```

Inside the container the application sees the files under `/documents`. Sources
therefore have to be registered with the container path:

```yaml
- kind: PDF_DIR
  name: ibm-db2
  baseUri: /documents/ibm/db2
  licenseTag: IBM_COPYRIGHT
  configJson: '{"product":"db2","version":"11.5","lang":"en","recursive":true}'
```

Example layout:

```text
documents/
└── ibm/
    ├── db2/*.pdf
    ├── cics/*.pdf
    ├── cobol/*.pdf
    └── zos/*.pdf
```

The folder is deliberately not in the Git index (only this README). IBM texts are
copyrighted and stay local.
