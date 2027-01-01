"""Batched engine with the same idea as HyFast: one fixed KV block [B,4,M,128]; each slot is filled alone, then all step together."""
import onnxruntime as ort,numpy as np,time
from tokenizers import Tokenizer
O=ort.OrtValue.ortvalue_from_numpy
class B:
    def __init__(s,path,tok,threads=4,slots=8,M=384,eos=120020,L=32):
        so=ort.SessionOptions(); so.intra_op_num_threads=threads; so.graph_optimization_level=ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED
        s.s=ort.InferenceSession(path,so,providers=["CPUExecutionProvider"]); s.tok=Tokenizer.from_file(tok); s.eos=eos; s.L=L; s.M=M; s.slots=slots
        s.names=[f"{l}.{k}" for l in range(L) for k in("key","value")]; s.a={k:np.zeros((slots,4,M,128),np.float32) for k in s.names}
        s.cached=[[] for _ in range(slots)]; s.calls=0
    def run(s,ids,pos,lens,total,lo,hi,keep,logits=False):
        b=s.s.io_binding(); n=hi-lo
        b.bind_ortvalue_input("input_ids",O(np.asarray(ids,np.int64))); b.bind_ortvalue_input("position_ids",O(np.asarray(pos,np.int64)))
        b.bind_ortvalue_input("seqlens_k",O(np.asarray(lens,np.int32)-1)); b.bind_ortvalue_input("total_sequence_length",O(np.array([total],np.int32))); b.bind_ortvalue_input("keep",O(np.asarray(keep,np.int64)))
        for k in s.names:
            x=s.a[k][lo:hi]; p=x.ctypes.data
            b.bind_input("past_key_values."+k,"cpu",0,np.float32,x.shape,p); b.bind_output("present."+k,"cpu",0,np.float32,x.shape,p)
        b.bind_output("next_token")
        if logits: b.bind_output("logits")
        s.s.run_with_iobinding(b); r=b.get_outputs(); s.calls+=1
        t=r[2*s.L].numpy(); s.lg=r[2*s.L+1].numpy() if logits else None
        return t
    def ids(s,u): return s.tok.encode("<｜hy_begin▁of▁sentence｜><｜hy_User｜>"+u+"<｜hy_Assistant｜>",add_special_tokens=False).ids
    def fill(s,slot,ids,logits=False):
        c=0; k=s.cached[slot]
        while c<min(len(k),len(ids)-1) and k[c]==ids[c]: c+=1
        t=s.run([ids[c:]],[range(c,len(ids))],[len(ids)],len(ids),slot,slot+1,[-1],logits); s.cached[slot]=list(ids); s.reused=c; return int(t[0,0])
    def many(s,users,max_new=160,sure=False):
        """All answers, at most `slots` at a time; a slot that is done takes the next text."""
        q=list(enumerate(users)); res=[None]*len(users); act={}; 
        def start(slot):
            while q:
                i,u=q.pop(0); ids=s.ids(u); t=s.fill(slot,ids,sure); p=s.lp(0) if sure else 0
                if t==s.eos: res[i]=("",1.0); continue
                act[slot]=[i,[t],len(ids),p,1]; return
            act.pop(slot,None)
        for k in range(s.slots): start(k)
        while act:
            hi=max(act)+1; ids=[[act[k][1][-1] if k in act else 0] for k in range(hi)]; pos=[[act[k][2] if k in act else 0] for k in range(hi)]
            lens=[act[k][2]+1 if k in act else 1 for k in range(hi)]
            # an idle slot writes at position 0 of its own cache: forget it
            for k in range(hi):
                if k not in act: s.cached[k]=[]
            t=s.run(ids,pos,lens,max(lens),0,hi,[-1],sure).copy(); lps=[s.lp(k) if sure and k in act else 0 for k in range(hi)]
            for k in sorted(act):
                a=act[k]; a[2]+=1; s.cached[k]=s.cached[k]+[a[1][-1]]; x=int(t[k,0])
                if sure: a[3]+=lps[k]; a[4]+=1
                if x==s.eos or len(a[1])>=max_new or a[2]>=s.M-1:
                    res[a[0]]=(s.tok.decode(a[1]).strip(),float(np.exp(a[3]/a[4]))); start(k)
                else: a[1].append(x)
        return res
    def lp(s,k):
        r=s.lg[k,0]; m=r.max(); return -float(np.log(np.exp(r-m).sum()))
