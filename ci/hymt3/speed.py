import sys,os,time; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__))); import engine,resource
P="将以下文本翻译为简体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n"
S=["まもなく3番線に、新大阪行きの電車がまいります。黄色い線の内側までお下がりください。","お会計はご一緒でよろしいですか。","台風の影響で、本日の運転は20時をもちまして終了いたします。お急ぎのお客様は、振替輸送をご利用ください。","こちらのお鍋は2人前からのご注文になります。","お部屋は7階の712号室でございます。"]
for th in [int(x) for x in sys.argv[3].split(',')]:
    t=time.time(); m=engine.Fast(sys.argv[1],sys.argv[2],th); load=time.time()-t; first=allt=tok=0
    for r in range(3):
        for s in S:
            m.generate(P+s)
            if r: first+=m.t_first; allt+=m.t_all; tok+=m.k
    print(f"threads {th}: load {load:.1f}s  first word {first/10*1000:.0f} ms  sentence {allt/10*1000:.0f} ms  per token {(allt-first)/tok*1000:.1f} ms  rss {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss/1e6:.2f} GB",flush=True); del m
