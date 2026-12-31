"""Hy-MT (hunyuan_v1_dense 1.8B) safetensors → compact ONNX for the app. usage: mk.py model.safetensors outdir --bits 4 --block 32 [--hi 'regex of 8-bit layers'] [--imp imp.npz]"""
import sys,json,struct,argparse,ctypes,re,os,numpy as np,onnx,time
from onnx import helper as h,TensorProto as T,numpy_helper as nh
p=argparse.ArgumentParser(); p.add_argument("src"); p.add_argument("out"); p.add_argument("--bits",type=int,default=4); p.add_argument("--block",type=int,default=32); p.add_argument("--block8",type=int,default=128); p.add_argument("--hi",default="$^"); p.add_argument("--asym",action="store_true"); p.add_argument("--imp"); p.add_argument("--vocab",type=int,default=0,help="keep the output layer to the first N rows (travel scripts), rows sorted by vocab.py"); p.add_argument("--max",type=int,default=1024); p.add_argument("--split",type=int,default=0,help="start a new weights file after this many MB"); a=p.parse_args()
os.makedirs(a.out,exist_ok=True); lib=ctypes.CDLL(os.path.dirname(os.path.abspath(__file__))+"/libquant.so"); lib.quant.restype=ctypes.c_double; lib.quant4a.restype=ctypes.c_double
f=open(a.src,"rb"); n=struct.unpack("<Q",f.read(8))[0]; H=json.loads(f.read(n)); mm=np.memmap(a.src,np.uint8,"r")
imp=np.load(a.imp) if a.imp else {}
def w(name):
    e=H[name]; s,t=e["data_offsets"]; raw=np.frombuffer(mm[8+n+s:8+n+t].tobytes(),np.uint16); o=np.empty(raw.size,np.float32)
    lib.bf16_to_f32(raw.ctypes.data_as(ctypes.c_void_p),o.ctypes.data_as(ctypes.c_void_p),ctypes.c_int64(raw.size)); return o.reshape(e["shape"])
FILES=[]
def newfile():
    FILES.append("weights.bin" if not a.split else "hymt3-%s.bin"%"abcdefgh"[len(FILES)]); return open(a.out+"/"+FILES[-1],"wb")
data=newfile(); inits=[]; nodes=[]
def ext(name,arr,dims=None,at=None):
    global data
    if at is None:
        if a.split and data.tell()>a.split*1e6: data.close(); data=newfile()
        while data.tell()%4096: data.write(b"\0"*(4096-data.tell()%4096))
        at=(FILES[-1],data.tell()); data.write(arr.tobytes())
    t=T(name=name,data_type=h.np_dtype_to_tensor_dtype(arr.dtype),data_location=T.EXTERNAL); t.dims.extend(dims or arr.shape)
    for k,v in(("location","weights.bin"),("offset",at),("length",arr.nbytes)): x=t.external_data.add(); x.key=k; x.value=str(v)
    inits.append(t); return at
def const(name,x): inits.append(nh.from_array(np.asarray(x),name)); return name
def add(op,i,o,dom="",**k): nodes.append(h.make_node(op,i,o,name=o[0]+"/"+op,domain=dom,**k)); return o[0]
def q(x,bits,bl,im=None):
    x=np.ascontiguousarray(x,np.float32); r,c=x.shape; nb=c//bl; blob=bl//2 if bits==4 else bl; o=np.empty((r,nb,blob),np.uint8); s=np.empty(r*nb,np.float32)
    e=lib.quant(x.ctypes.data_as(ctypes.c_void_p),ctypes.c_int64(r),ctypes.c_int64(c),bl,bits,im.astype(np.float32).ctypes.data_as(ctypes.c_void_p) if im is not None else None,o.ctypes.data_as(ctypes.c_void_p),s.ctypes.data_as(ctypes.c_void_p)); return o,s,e
def q4a(x,bl,im=None):
    x=np.ascontiguousarray(x,np.float32); r,c=x.shape; nb=c//bl; o=np.empty((r,nb,bl//2),np.uint8); s=np.empty(r*nb,np.float32); z=np.empty(r*((nb+1)//2),np.uint8); P=ctypes.c_void_p
    e=lib.quant4a(x.ctypes.data_as(P),ctypes.c_int64(r),ctypes.c_int64(c),bl,im.astype(np.float32).ctypes.data_as(P) if im is not None else None,o.ctypes.data_as(P),s.ctypes.data_as(P),z.ctypes.data_as(P)); return o,s,z,e
MS="com.microsoft"; L=32; HD=16; KV=4; D=128; errs=[]
def mmul(name,i,o,key):
    bits=8 if re.search(a.hi,name) else a.bits; bl=a.block8 if bits==8 else a.block; x=w(name+".weight"); zp=None
    if a.asym and bits==4: c,s,zp,e=q4a(x,bl,imp[key] if key in imp else None)
    else: c,s,e=q(x,bits,bl,imp[key] if key in imp else None)
    errs.append((e,name,bits))
    ext(name+".q",c); ext(name+".s",s); z=[]
    if zp is not None: ext(name+".z",zp); z=[name+".z"]
    return add("MatMulNBits",[i,name+".q",name+".s"]+z,[o],MS,K=x.shape[1],N=x.shape[0],bits=bits,block_size=bl,accuracy_level=4)
base=10000.0*1000.0**(D/(D-2)); inv=1.0/(base**(np.arange(0,D,2,dtype=np.float64)/D)); pos=np.arange(a.max)[:,None]*inv[None]
const("cos_cache",np.cos(pos).astype(np.float32)); const("sin_cache",np.sin(pos).astype(np.float32)); np.save(a.out+"/inv.npy",inv)
const("sq",np.array([0,0,HD,D],np.int64)); const("sk",np.array([0,0,KV,D],np.int64)); const("s3",np.array([0,0,-1],np.int64)); const("last",np.array([-1],np.int64))
emb=w("model.embed_tokens.weight"); V,C=emb.shape; b8=a.block8; 
if a.vocab:
    import vocab; order,N=vocab.order(V); emb=emb[order]; inv_=np.empty(V,np.int64); inv_[order]=np.arange(V); ext("tok.in",inv_.astype(np.int32)); ext("tok.out",order.astype(np.int64)); IDS=add("Gather",["tok.in","input_ids"],["ids2"])
else: N=V; IDS="input_ids"
c,s,e=q(emb,8,b8); s=s.reshape(V,-1); errs.append((e,"emb",8)); at=ext("emb.q",c,[V,C]); ats=ext("emb.s",s,[V,C//b8]); ext("lm.q",c[:N],None,at); ext("lm.s",s[:N].reshape(-1),None,ats); del emb,c,s
add("Gather",["emb.q",IDS],["e0"]); add("Cast",["e0"],["e1"],to=1); const("z128",np.array(128,np.float32)); add("Sub",["e1","z128"],["e2"])
const("sb",np.array([0,0,C//b8,b8],np.int64)); add("Reshape",["e2","sb"],["e3"]); add("Gather",["emb.s",IDS],["e4"]); const("ax3",np.array([3],np.int64)); add("Unsqueeze",["e4","ax3"],["e5"]); add("Mul",["e3","e5"],["e6"]); x=add("Reshape",["e6","s3"],["emb"])
def norm(i,name,o): const(name,w(name)); return add("SimplifiedLayerNormalization",[i,name],[o],"",axis=-1,epsilon=1e-5,stash_type=1)
t0=time.time()
for l in range(L):
    P=f"model.layers.{l}."; t=f"L{l}"
    y=norm(x,P+"input_layernorm.weight",t+"n1")
    qq=mmul(P+"self_attn.q_proj",y,t+"q",f"{l}.a"); k=mmul(P+"self_attn.k_proj",y,t+"k",f"{l}.a"); v=mmul(P+"self_attn.v_proj",y,t+"v",f"{l}.a")
    for z,hn,sh,nm in((qq,HD,"sq","query"),(k,KV,"sk","key")):
        r=add("RotaryEmbedding",[z,"position_ids","cos_cache","sin_cache"],[z+"r"],MS,interleaved=0,num_heads=hn,rotary_embedding_dim=D)
        r=add("Reshape",[r,sh],[z+"4"]); r=norm(r,P+f"self_attn.{nm}_layernorm.weight",z+"n"); add("Reshape",[r,"s3"],[z+"x"])
    add("GroupQueryAttention",[qq+"x",k+"x",v,f"past_key_values.{l}.key",f"past_key_values.{l}.value","seqlens_k","total_sequence_length"],[t+"att",f"present.{l}.key",f"present.{l}.value"],MS,num_heads=HD,kv_num_heads=KV,do_rotary=0)
    y=add("Add",[x,mmul(P+"self_attn.o_proj",t+"att",t+"o",f"{l}.o")],[t+"r1"]); m=norm(y,P+"post_attention_layernorm.weight",t+"n2")
    up=mmul(P+"mlp.up_proj",m,t+"up",f"{l}.m"); ga=mmul(P+"mlp.gate_proj",m,t+"ga",f"{l}.m"); g=add("QuickGelu",[ga],[t+"act"],MS,alpha=1.0)
    x=add("Add",[y,mmul(P+"mlp.down_proj",add("Mul",[g,up],[t+"m"]),t+"d",f"{l}.d")],[t+"out"])
x=add("Gather",[x,"last"],["h_last"],axis=1); x=norm(x,"model.norm.weight","h_norm")
add("MatMulNBits",[x,"lm.q","lm.s"],["logits"],MS,K=C,N=N,bits=8,block_size=b8,accuracy_level=4); 
if a.vocab: add("ArgMax",["logits"],["nt0"],axis=-1,keepdims=0); add("Gather",["tok.out","nt0"],["next_token"])
else: add("ArgMax",["logits"],["next_token"],axis=-1,keepdims=0)
F=T.FLOAT;I=T.INT64; vi=h.make_tensor_value_info
ins=[vi("input_ids",I,[1,"s"]),vi("position_ids",I,[1,"s"]),vi("seqlens_k",T.INT32,[1]),vi("total_sequence_length",T.INT32,[1])]; outs=[vi("next_token",I,[1,1]),vi("logits",F,[1,1,N])]
for l in range(L):
    for k in("key","value"): ins.append(vi(f"past_key_values.{l}.{k}",F,[1,KV,"p",D])); outs.append(vi(f"present.{l}.{k}",F,[1,KV,"t",D]))
data.close(); mdl=h.make_model(h.make_graph(nodes,"hymt",ins,outs,inits),opset_imports=[h.make_opsetid("",21),h.make_opsetid(MS,1)],ir_version=10); onnx.save(mdl,a.out+"/model.onnx")
if a.vocab:   # a second graph that may answer in any language: same weights, whole output layer
    g=mdl.graph
    for t in g.initializer:
        if t.name in("lm.q","lm.s"):
            full=[V,C//b8,b8] if t.name=="lm.q" else [V*(C//b8)]; del t.dims[:]; t.dims.extend(full)
            for x in t.external_data:
                if x.key=="length": x.value=str(int(np.prod(full))*(1 if t.name=="lm.q" else 4))
    for n in g.node:
        if n.name=="logits/MatMulNBits":
            for at_ in n.attribute:
                if at_.name=="N": at_.i=V
    for o in g.output:
        if o.name=="logits": o.type.tensor_type.shape.dim[2].dim_value=V
    onnx.save(mdl,a.out+"/model_all.onnx")
errs.sort(reverse=True); print("time",round(time.time()-t0),"size",sum(os.path.getsize(a.out+"/"+f) for f in FILES)/1e6,"worst",errs[:6],"mean",np.mean([e[0] for e in errs]))
