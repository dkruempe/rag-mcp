#!/usr/bin/env python3
"""Latency benchmark for a local DE->EN translation model.

Not part of the build. Needs a venv with onnxruntime + tokenizers and the
Xenova/opus-mt-de-en ONNX files in /tmp/opencode/mt:

  python3 -m venv .venv && .venv/bin/pip install onnxruntime tokenizers
  # encoder_model_quantized.onnx, decoder_model_quantized.onnx,
  # decoder_with_past_model_quantized.onnx, tokenizer.json from
  # https://huggingface.co/Xenova/opus-mt-de-en/tree/main/onnx
  # (tokenizer.json needs its "Precompiled" normalizer replaced, see
  # docs/PLAN-GERMAN-EXECUTION.md)
  .venv/bin/python scripts/bench-translation.py

Measured 2026-10-31 on the E3-1225 v3: p50 287-303 ms, p95 410-431 ms for
35 German questions, 1 and 2 threads. That is ~10x over the 40 ms gate, so
the model was rejected.
"""
import json
import statistics
import time

import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

MODEL_DIR = "/tmp/opencode/mt"
TOK = Tokenizer.from_file(f"{MODEL_DIR}/tokenizer.json")
TOK.enable_truncation(max_length=128)
TOK.enable_padding(pad_id=58100, pad_token="</s>")
START = 58100
EOS = 0
MAX_NEW = 48

QUESTIONS = [
    "Was ist der Pufferpool in Db2?",
    "Wie rufe ich ein Programm in JCL auf?",
    "Wie funktioniert die chunk-orientierte Verarbeitung in Spring Batch?",
    "Wie definiere ich eine transiente Datenqueue in CICS?",
    "Wie sperre ich eine Tabelle explizit?",
    "Wie kopiere ich ein Datenelement in ein anderes?",
    "Wie setze ich aktive Profile programmatisch?",
    "Wie lese ich von einer HADR-Standby-Datenbank?",
    "Wie erhöhe ich den Speicher für den Sortierbereich?",
    "Wie lese ich den Ausführungsplan einer Abfrage?",
    "Wie stelle ich eine Datenbank aus einer Sicherung wieder her?",
    "Wie übergebe ich Daten zwischen CICS-Programmen?",
    "Wie definiere ich eine Datei in CICS?",
    "Wie funktioniert die Kommunikation zwischen zwei CICS-Regionen?",
    "Wie sichere ich CICS-Ressourcen mit RACF?",
    "Wie verbessere ich die Leistung einer CICS-Region?",
    "Wie durchlaufe ich eine Tabelle mit PERFORM VARYING?",
    "Wie prüfe ich den Inhalt eines Feldes mit INSPECT?",
    "Wie binde ich eine kopierte Datenstruktur ein?",
    "Wie behandle ich Dateifehler in COBOL?",
    "Wie rufe ich ein COBOL-Unterprogramm auf?",
    "Wie kopiere ich ein Dataset mit IEBGENER?",
    "Was bedeutet der Parameter DISP in einem DD-Statement?",
    "Wie katalogisiere ich ein Dataset?",
    "Wie läuft ein Job in z/OS ab?",
    "Wie prüfe ich den Status eines Jobs mit SDSF?",
    "Wie konfiguriere ich eine Datenbankverbindung?",
    "Wie ändere ich den Port des eingebetteten Servers?",
    "Wie aktiviere ich das Logging für ein Paket?",
    "Wie schreibe ich einen Integrationstest?",
    "Wie lese ich Konfigurationswerte aus einer Datei?",
    "Wie definiere ich einen Step?",
    "Wie starte ich einen Batch-Job?",
    "Wie schreibe ich Daten in eine Datei?",
    "Wie verhindere ich, dass ein Job erneut läuft?",
]


def session(name, threads):
    so = ort.SessionOptions()
    so.intra_op_num_threads = threads
    so.inter_op_num_threads = 1
    so.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
    return ort.InferenceSession(f"{MODEL_DIR}/{name}", so,
                                providers=["CPUExecutionProvider"])


def translate(text, enc, dec, dec_past):
    batch = TOK.encode_batch([text])
    ids = np.array([batch[0].ids], dtype=np.int64)
    mask = np.array([batch[0].attention_mask], dtype=np.int64)
    hidden = enc.run(None, {"input_ids": ids, "attention_mask": mask})[0]
    out_ids = []
    current = np.array([[START]], dtype=np.int64)
    outputs = dec.run(None, {"input_ids": current,
                             "encoder_hidden_states": hidden,
                             "encoder_attention_mask": mask})
    names = [o.name for o in dec.get_outputs()]
    past = {name.replace("present.", "past_key_values."): value
            for name, value in zip(names[1:], outputs[1:])}
    logits = outputs[0]
    for step in range(MAX_NEW):
        nxt = int(np.argmax(logits[0, -1]))
        if nxt == EOS:
            break
        out_ids.append(nxt)
        current = np.array([[nxt]], dtype=np.int64)
        feeds = dict(past)
        feeds["input_ids"] = current
        feeds["encoder_attention_mask"] = mask
        outputs = dec_past.run(None, feeds)
        names = [o.name for o in dec_past.get_outputs()]
        logits = outputs[0]
        for name, value in zip(names[1:], outputs[1:]):
            past[name.replace("present.", "past_key_values.")] = value
    return TOK.decode(out_ids)


def bench(threads, runs=200):
    enc = session("encoder_model_quantized.onnx", threads)
    dec = session("decoder_model_quantized.onnx", threads)
    dec_past = session("decoder_with_past_model_quantized.onnx", threads)
    for q in QUESTIONS[:5]:
        translate(q, enc, dec, dec_past)
    times = []
    for i in range(runs):
        q = QUESTIONS[i % len(QUESTIONS)]
        t0 = time.perf_counter()
        translate(q, enc, dec, dec_past)
        times.append((time.perf_counter() - t0) * 1000)
    times.sort()
    p50 = statistics.median(times)
    p95 = times[int(len(times) * 0.95) - 1]
    print(f"threads={threads} n={runs} p50={p50:.1f} ms p95={p95:.1f} ms max={times[-1]:.1f} ms")
    return p50, p95


if __name__ == "__main__":
    enc = session("encoder_model_quantized.onnx", 2)
    dec = session("decoder_model_quantized.onnx", 2)
    dec_past = session("decoder_with_past_model_quantized.onnx", 2)
    for q in ["Was ist der Pufferpool in Db2?", "Wie rufe ich ein Programm in JCL auf?",
              "Wie funktioniert die chunk-orientierte Verarbeitung in Spring Batch?"]:
        print(f"  {q}\n   -> {translate(q, enc, dec, dec_past)}")
    bench(1)
    bench(2)
