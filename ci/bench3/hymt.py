"""Greedy HY-MT1.5-1.8B (RTranslator's int8 ONNX), same prompt format as the app."""
import numpy as np, onnxruntime as ort
from tokenizers import Tokenizer
import os
D=os.environ.get("HYMT_DIR", "/home/claude/dl/hymt/x/HY-MT") + "/"
class HyMT:
    def __init__(self, threads=8):
        so=ort.SessionOptions(); so.intra_op_num_threads=threads
        self.s=ort.InferenceSession(D+"model_int8_final.onnx", so, providers=["CPUExecutionProvider"])
        self.tok=Tokenizer.from_file(D+"tokenizer.json")
        self.eos=self.tok.token_to_id("<｜hy_place▁holder▁no▁2｜>")
        self.L=sum(1 for i in self.s.get_inputs() if i.name.endswith(".key"))
    def generate(self, user, max_new=128):
        prompt="<｜hy_begin▁of▁sentence｜><｜hy_User｜>"+user+"<｜hy_Assistant｜>"
        ids=self.tok.encode(prompt, add_special_tokens=False).ids
        past={f"past_key_values.{i}.{k}":np.zeros((1,4,0,128),np.float32) for i in range(self.L) for k in ("key","value")}
        inp=np.array([ids],np.int64); out=[]; total=len(ids)
        for step in range(max_new):
            feed={"input_ids":inp,"attention_mask":np.ones((1,total),np.int64),**past}
            res=self.s.run(None,feed)
            nxt=int(res[0][0,-1].argmax())
            if nxt==self.eos: break
            out.append(nxt)
            names=[o.name for o in self.s.get_outputs()]
            past={n.replace("present","past_key_values"):r for n,r in zip(names,res) if n.startswith("present")}
            inp=np.array([[nxt]],np.int64); total+=1
        return self.tok.decode(out).strip()
def plain(text, tgt="简体中文"):
    return "将以下文本翻译为"+tgt+"，注意只需要输出翻译后的结果，不要额外解释：\n\n"+text
def terms(text, pairs, tgt="简体中文"):
    if not pairs: return plain(text,tgt)
    return "参考下面的翻译：\n"+"".join(f"{a} 翻译成 {b}\n" for a,b in pairs)+"\n将以下文本翻译为"+tgt+"，注意只需要输出翻译后的结果，不要额外解释：\n"+text
def context(text, ctx, tgt="简体中文"):
    return ctx+"\n参考上面的信息，把下面的文本翻译成"+tgt+"，注意不需要翻译上文，也不要额外解释：\n"+text
if __name__=="__main__":
    import sys,time
    m=HyMT(); t=time.time()
    for s in sys.argv[1:]: print(s,"→",m.generate(plain(s)))
    print(round(time.time()-t,1),"s")
