"""run_eval.py model.onnx tokenizer.json out.json threads plan... — the app's own prompts; keeps outputs and times"""
import sys,json,os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); import engine
m=engine.Fast(sys.argv[1],sys.argv[2],int(sys.argv[4])); out={}
for f in sys.argv[5:]:
    rows=[]
    for line in open(f,encoding='utf-8'):
        p=line.rstrip('\n').split('\t'); src,facts,kind,text=p[:4]; text=text.replace('\\n','\n')
        if kind=='FIXED': rows.append([src,facts,text,'FIXED',0,0,0]); continue
        o=m.generate(text); rows.append([src,facts,o,'M',round(m.t_first,4),round(m.t_all,4),m.k])
    out[os.path.basename(f)[:-5]]=rows; json.dump(out,open(sys.argv[3],'w'),ensure_ascii=False,indent=0)
