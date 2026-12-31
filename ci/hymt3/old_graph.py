"""Compact decoder graph for the HY-MT weights the phone already has.
Same weights file (model_int8_final.onnx.data), new graph: rotary + group-query attention in one node each, keys and values
written into one fixed buffer, only the last position goes through the output layer, and the graph returns the token itself.
usage: build_graph.py <dir with model_int8_final.onnx> <out.onnx> [max_len]"""
import sys, onnx, numpy as np
from onnx import helper as h, TensorProto as T, numpy_helper as nh
src=onnx.load(sys.argv[1]+"/model_int8_final.onnx",load_external_data=False); MAX=int(sys.argv[3]) if len(sys.argv)>3 else 1024
init={t.name:t for t in src.graph.initializer}
def arr(name):
    t=init[name]
    if t.data_location==T.EXTERNAL:
        e={x.key:x.value for x in t.external_data}
        d=np.fromfile(sys.argv[1]+"/"+e["location"],dtype=h.tensor_dtype_to_np_dtype(t.data_type),count=int(np.prod(t.dims)),offset=int(e.get("offset",0)))
        return d.reshape(t.dims)
    return nh.to_array(t)
nb={n.name:n for n in src.graph.node if n.op_type=="MatMulNBits"}
inv=arr("onnx::Expand_514").reshape(-1); L=32; H=16; KV=4; D=128
nodes=[]; inits=[]; used=set()
def use(name):
    if name not in used: used.add(name); inits.append(init[name])
    return name
def const(name,a): inits.append(nh.from_array(np.asarray(a),name)); return name
def add(op,i,o,dom="",**a): nodes.append(h.make_node(op,i,o,name=o[0]+"/"+op,domain=dom,**a)); return o[0]
MS="com.microsoft"
pos=np.arange(MAX,dtype=np.float32)[:,None]*inv[None,:]
const("cos_cache",np.cos(pos).astype(np.float32)); const("sin_cache",np.sin(pos).astype(np.float32))
const("sq",np.array([0,0,H,D],np.int64)); const("sk",np.array([0,0,KV,D],np.int64)); const("s3",np.array([0,0,-1],np.int64))
const("one",np.array([1],np.int64)); const("last",np.array([-1],np.int64)); const("i0",np.array(0,np.int64))
add("Gather",[use("model.embed_tokens.weight_quantized"),"input_ids"],["emb_q"])
g=next(n for n in src.graph.node if n.op_type=="DequantizeLinear")
x=add("DequantizeLinear",["emb_q",use(g.input[1]),use(g.input[2])],["emb"])
def mm(path,i,o):
    n=nb[path+"_Q8"]; at={a.name:h.get_attribute_value(a) for a in n.attribute}
    return add("MatMulNBits",[i]+[use(w) for w in n.input[1:]],[o],MS,**at)
def rms(i,w,o): return add("SimplifiedLayerNormalization",[i,use(w)],[o],"",axis=-1,epsilon=float(1e-5),stash_type=1)
for l in range(L):
    p=f"/model/layers.{l}"; w=f"model.layers.{l}"; t=f"L{l}"
    a=rms(x,w+".input_layernorm.weight",t+"n1")
    q=mm(p+"/self_attn/q_proj/MatMul",a,t+"q"); k=mm(p+"/self_attn/k_proj/MatMul",a,t+"k"); v=mm(p+"/self_attn/v_proj/MatMul",a,t+"v")
    for z,heads,shape,nm in ((q,H,"sq","query"),(k,KV,"sk","key")):
        r=add("RotaryEmbedding",[z,"position_ids","cos_cache","sin_cache"],[z+"r"],MS,interleaved=0,num_heads=heads,rotary_embedding_dim=D)
        r=add("Reshape",[r,shape],[z+"4"]); r=rms(r,w+f".self_attn.{nm}_layernorm.weight",z+"n"); add("Reshape",[r,"s3"],[z+"x"])
    add("GroupQueryAttention",[q+"x",k+"x",v,f"past_key_values.{l}.key",f"past_key_values.{l}.value","seqlens_k","total_sequence_length"],
        [t+"att",f"present.{l}.key",f"present.{l}.value"],MS,num_heads=H,kv_num_heads=KV,do_rotary=0)
    o=mm(p+"/self_attn/o_proj/MatMul",t+"att",t+"o"); y=add("Add",[x,o],[t+"r1"])
    m=rms(y,w+".post_attention_layernorm.weight",t+"n2")
    up=mm(p+"/mlp/up_proj/MatMul",m,t+"up"); ga=mm(p+"/mlp/gate_proj/MatMul",m,t+"ga")
    ac=add("QuickGelu",[ga],[t+"act"],MS,alpha=1.0)
    d=mm(p+"/mlp/down_proj/MatMul",add("Mul",[ac,up],[t+"m"]),t+"d"); x=add("Add",[y,d],[t+"out"])
x=add("Gather",[x,"last"],["h_last"],axis=1); x=rms(x,"model.norm.weight","h_norm")
mm("/lm_head/MatMul",x,"logits"); add("ArgMax",["logits"],["next_token"],axis=-1,keepdims=0)
f=T.FLOAT; I=T.INT64
ins=[h.make_tensor_value_info("input_ids",I,[1,"s"]),h.make_tensor_value_info("position_ids",I,[1,"s"]),h.make_tensor_value_info("seqlens_k",T.INT32,[1]),h.make_tensor_value_info("total_sequence_length",T.INT32,[1])]
outs=[h.make_tensor_value_info("next_token",I,[1,1]),h.make_tensor_value_info("logits",f,[1,1,"vocab"])]
for l in range(L):
    for k in("key","value"):
        ins.append(h.make_tensor_value_info(f"past_key_values.{l}.{k}",f,[1,KV,"p",D])); outs.append(h.make_tensor_value_info(f"present.{l}.{k}",f,[1,KV,"t",D]))
m=h.make_model(h.make_graph(nodes,"hymt_fast",ins,outs,inits),opset_imports=[h.make_opsetid("",21),h.make_opsetid(MS,1)],ir_version=10)
onnx.save(m,sys.argv[2]); print(len(nodes),"nodes",len(m.SerializeToString()))
