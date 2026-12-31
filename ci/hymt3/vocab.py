"""Row order of the vocabulary with everything a Chinese or Japanese travel sentence can contain first, so the output layer can stop there."""
import os,numpy as np
from tokenizers import Tokenizer
def order(V,tok=os.environ.get("TOK","tok.json"),eos=(120020,)):
    inv={v:k for k,v in Tokenizer.from_file(tok).get_vocab().items()}
    bs=[*range(33,127),*range(161,173),*range(174,256)]; cs=bs[:]
    for b in range(256):
        if b not in bs: bs.append(b); cs.append(256+len(bs)-189)
    D={chr(c):b for b,c in zip(bs,cs)}
    ok=lambda c: ord(c)<128 or 0x3000<=ord(c)<=0x30ff or 0x4e00<=ord(c)<=0x9fff or 0xff00<=ord(c)<=0xffef or 0x2000<=ord(c)<=0x2bff or c in "°·×"
    def keep(i):
        s=inv.get(i)
        if i in eos: return True
        if s is None or any(c not in D for c in s): return False
        try: u=bytes(D[c] for c in s).decode()
        except UnicodeDecodeError: return True
        if all(ord(c)<128 for c in u): return i<20000 or len(u.strip())<=3
        return all(map(ok,u))
    k=[i for i in range(V) if keep(i)]; S=set(k); return np.array(k+[i for i in range(V) if i not in S]),len(k)
