"""Standalone confirmation pilot. Run this module, not the legacy portal."""
import hashlib
import hmac
import os
import re
import sqlite3
import time
from contextlib import closing
from typing import Literal

from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import HTMLResponse
from pydantic import BaseModel, Field

app = FastAPI(title="RouteCopilot confirmation pilot", docs_url=None, redoc_url=None, openapi_url=None)
TTL_MS = 24 * 60 * 60 * 1000
TOKEN_PATTERN = re.compile(r"^[a-f0-9]{64}$")
DB_PATH = os.environ.get("RC_PILOT_DB", "confirmations_pilot.sqlite3")

def now():
    return int(time.time() * 1000)

def digest(token):
    if not TOKEN_PATTERN.fullmatch(token):
        raise HTTPException(404, "Link inválido")
    return hashlib.sha256(token.encode()).hexdigest()

def authorize(header):
    key = os.environ.get("RC_PILOT_KEY", "")
    if len(key) < 32:
        raise HTTPException(503, "Piloto não configurado")
    if not hmac.compare_digest((header or "").encode(), ("Bearer " + key).encode()):
        raise HTTPException(401, "Não autorizado")

def db():
    con = sqlite3.connect(DB_PATH, timeout=5)
    con.execute("CREATE TABLE IF NOT EXISTS confirmations (token_hash TEXT PRIMARY KEY, expiry INTEGER NOT NULL, choice TEXT, confirmed_at INTEGER)")
    con.execute("DELETE FROM confirmations WHERE expiry <= ?", (now(),))
    con.commit()
    return con

class Batch(BaseModel):
    tokens: list[str] = Field(min_length=1, max_length=500)

class Answer(BaseModel):
    choice: Literal["HANDS", "PORTER", "NOBODY_AVAILABLE"]

@app.middleware("http")
async def privacy(request, call_next):
    response = await call_next(request)
    response.headers["Cache-Control"] = "no-store"
    response.headers["Referrer-Policy"] = "no-referrer"
    response.headers["X-Content-Type-Options"] = "nosniff"
    response.headers["X-Frame-Options"] = "DENY"
    response.headers["Content-Security-Policy"] = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'"
    return response

@app.get("/health")
def health():
    return {"ok": True}

@app.post("/v2/prepare")
def prepare(body: Batch, authorization: str = Header(default="")):
    authorize(authorization)
    ids = [digest(t) for t in set(body.tokens)]
    with closing(db()) as con, con:
        con.executemany("INSERT OR IGNORE INTO confirmations(token_hash, expiry) VALUES (?, ?)", [(t, now()+TTL_MS) for t in ids])
    return {"ok": True}

@app.post("/v2/responses")
def responses(body: Batch, authorization: str = Header(default="")):
    authorize(authorization)
    pairs = {digest(t): t for t in set(body.tokens)}
    params = ",".join("?" for _ in pairs)
    with closing(db()) as con:
        rows = con.execute("SELECT token_hash,choice,confirmed_at FROM confirmations WHERE expiry>? AND choice IS NOT NULL AND token_hash IN ("+params+")", (now(), *pairs)).fetchall()
    return {"responses": {pairs[h]: {"choice": c, "confirmed_at": ts} for h,c,ts in rows}}

@app.post("/v2/answer/{token}")
def answer(token: str, body: Answer):
    with closing(db()) as con, con:
        result = con.execute("UPDATE confirmations SET choice=?,confirmed_at=? WHERE token_hash=? AND expiry>?", (body.choice,now(),digest(token),now()))
        if not result.rowcount:
            raise HTTPException(404, "Link expirado ou inválido")
    return {"ok": True}

PAGE = """<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>RouteCopilot — Confirme sua entrega</title><style>
*{box-sizing:border-box}body{margin:0;background:#f4f6fa;color:#17243d;font:16px system-ui}main{max-width:480px;margin:32px auto;padding:20px}h1{font-size:26px}header{background:#17243d;color:white;padding:20px;border-radius:16px;font-size:25px;font-weight:bold}header span{color:#ff841f}section{margin-top:16px;background:white;border-radius:16px;padding:20px}label{display:block;border:1px solid #dce4ec;border-radius:10px;padding:15px;margin:10px 0}button{width:100%;border:0;border-radius:10px;background:#ed6508;color:white;font-size:16px;font-weight:bold;padding:15px;margin-top:12px}p{line-height:1.5}small{color:#59677c}</style>
<main><header>Route<span>Copilot</span></header><section><h1>Confirme sua entrega</h1><p>Haverá alguém disponível para receber sua encomenda?</p><form id="form"><label><input type="radio" name="choice" value="HANDS" required> Sim, estou em casa</label><label><input type="radio" name="choice" value="PORTER"> Outra pessoa pode receber</label><label><input type="radio" name="choice" value="NOBODY_AVAILABLE"> Não haverá ninguém</label><button id="send">Confirmar disponibilidade</button></form><p id="status" role="status"></p><small>Não informe senhas, códigos de entrega, documentos ou dados bancários. Esta resposta é apenas uma indicação de disponibilidade. O link expira em até 24 horas.</small></section></main>
<script>const form=document.getElementById('form'),status=document.getElementById('status'),button=document.getElementById('send');form.addEventListener('submit',async e=>{e.preventDefault();button.disabled=true;try{const token=location.pathname.split('/').pop();const choice=new FormData(form).get('choice');const r=await fetch('/v2/answer/'+encodeURIComponent(token),{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({choice})});if(!r.ok)throw Error();status.textContent='Resposta registrada! O entregador poderá consultar sua disponibilidade.';}catch{status.textContent='Não foi possível confirmar. Verifique a conexão ou a validade do link.';}finally{button.disabled=false;}});</script></html>"""

@app.get("/c/{token}", response_class=HTMLResponse)
def page(token: str):
    with closing(db()) as con:
        row = con.execute("SELECT 1 FROM confirmations WHERE token_hash=? AND expiry>?",(digest(token),now())).fetchone()
    if not row:
        raise HTTPException(404, "Link expirado ou inválido")
    return PAGE
