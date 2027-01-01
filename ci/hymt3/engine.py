# One text at a time through the graph of the app (ci/hymt3/batch_graph.py made it take several; keep = -1: only the last position gets an output).
import onnxruntime as ort,numpy as np,time
from tokenizers import Tokenizer
class Fast:
    def __init__(s,path,tok,threads=4,maxlen=512,share=True,eos=120020,L=32,**cfg):
        so=ort.SessionOptions(); so.intra_op_num_threads=threads
        for k,v in cfg.items(): so.add_session_config_entry(k.replace("__","."),v)
        s.s=ort.InferenceSession(path,so,providers=["CPUExecutionProvider"]); s.tok=Tokenizer.from_file(tok); s.eos=eos if isinstance(eos,(set,list,tuple)) else {eos}; s.L=L
        s.M=maxlen; s.kv={f"{l}.{k}":ort.OrtValue.ortvalue_from_numpy(np.zeros((1,4,maxlen,128),np.float32)) for l in range(L) for k in("key","value")}
        s.cached=[]
    def step(s,ids,start,logits=False):
        n=len(ids); b=s.s.io_binding(); O=ort.OrtValue.ortvalue_from_numpy
        b.bind_ortvalue_input("input_ids",O(np.array([ids],np.int64))); b.bind_ortvalue_input("position_ids",O(np.arange(start,start+n,dtype=np.int64)[None]))
        b.bind_ortvalue_input("seqlens_k",O(np.array([start+n-1],np.int32))); b.bind_ortvalue_input("total_sequence_length",O(np.array([start+n],np.int32))); b.bind_ortvalue_input("keep",O(np.array([-1],np.int64)))
        for k,v in s.kv.items(): b.bind_ortvalue_input("past_key_values."+k,v); b.bind_ortvalue_output("present."+k,v)
        b.bind_output("next_token"); 
        if logits: b.bind_output("logits")
        s.s.run_with_iobinding(b); r=b.copy_outputs_to_cpu(); s.lg=r[-1] if logits else None
        return int(r[-2 if logits else -1].reshape(-1)[0]) if False else int(b.get_outputs()[2*s.L].numpy().reshape(-1)[0])
    def ids(s,user): return s.tok.encode("<｜hy_begin▁of▁sentence｜><｜hy_User｜>"+user+"<｜hy_Assistant｜>",add_special_tokens=False).ids
    def generate(s,user,max_new=128,reuse=True):
        ids=s.ids(user); c=0
        if reuse:
            while c<min(len(s.cached),len(ids)-1) and s.cached[c]==ids[c]: c+=1
        s.reused=c; t=time.time(); nx=s.step(ids[c:],c); s.t_first=time.time()-t; pos=len(ids); out=[]
        while nx not in s.eos and len(out)<max_new: out.append(nx); nx=s.step([nx],pos); pos+=1
        s.cached=ids+out; s.n=len(ids); s.k=len(out); s.t_all=time.time()-t
        return s.tok.decode(out).strip()
