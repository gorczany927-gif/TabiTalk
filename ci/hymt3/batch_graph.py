"""Batch + choice of positions for the app's compact graphs: inputs become [b,s], 'last' becomes the input keep. usage: regraph.py in.onnx out.onnx"""
import sys,onnx
from onnx import helper as h,TensorProto as T
m=onnx.load(sys.argv[1],load_external_data=False); g=m.graph
def dim(v,i,name): d=v.type.tensor_type.shape.dim[i]; d.Clear(); d.dim_param=name
for v in list(g.input)+list(g.output): dim(v,0,"b")
for v in g.input:
    if v.name=="total_sequence_length":
        d=v.type.tensor_type.shape.dim[0]; d.Clear(); d.dim_value=1
for v in g.output:
    if v.name in("next_token","logits"): dim(v,1,"k")
for t in list(g.initializer):
    if t.name=="last": g.initializer.remove(t)
for n in g.node:
    for i,x in enumerate(n.input):
        if x=="last": n.input[i]="keep"
g.input.append(h.make_tensor_value_info("keep",T.INT64,["k"]))
onnx.save(m,sys.argv[2]); print(len(m.SerializeToString()))
