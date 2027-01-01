import sys,time,resource,beng
P="将以下文本翻译为简体中文，注意只需要输出翻译后的结果，不要额外解释：\n\n"
N="""チャーシューメン
ねぎとろ巻き
若鶏の唐揚げ甘酢あんかけ
海老と帆立のクリームコロッケ
季節の野菜天ぷら盛り合わせ
厚切りベーコンのポテトサラダ
鶏もも肉の塩麹焼き
牛すじ煮込み
いちごのショートケーキ
抹茶あんみつ
たこの酢の物
本日のおすすめ鮮魚
辛味噌野菜たっぷりラーメン
とろーり半熟煮たまご
ほうれん草とベーコンのソテー
小鉢三種盛り""".split("\n")
S=["台風の影響で、本日の運転は20時をもちまして終了いたします。お急ぎのお客様は、振替輸送をご利用ください。","こちらのお鍋は2人前からのご注文になります。","整理券を取って、降りるときに前の表示を見て、その番号の運賃を入れてください。","お会計はご一緒でよろしいですか。","本堂内は撮影禁止です。境内での撮影は自由ですが、三脚のご使用はお控えください。","申し訳ございません、ただいま満席でして、30分ほどお待ちいただきますがよろしいですか。","お部屋は7階の712号室でございます。","開封後はお早めにお召し上がりください。"]
for n in (1,2,3,4,6,8):
    b=beng.B(sys.argv[1],sys.argv[2],4,n); b.many([P+x for x in N[:n]])
    r=[]
    for L in (N,S):
        ts=[]
        for _ in range(3): t=time.time(); b.many([P+x for x in L]); ts.append(time.time()-t)
        r.append(min(ts))
    # one decode step alone
    import numpy as np
    ids=[[100]]*n; t=time.time()
    for k in range(20): b.run(ids,[[60+k]]*n,[61+k]*n,61+k,0,n,[-1])
    print(f"slots {n}: 16 dish names {r[0]:.2f} s, 8 sentences {r[1]:.2f} s, one step {(time.time()-t)/20*1000:.0f} ms, rss {resource.getrusage(resource.RUSAGE_SELF).ru_maxrss/1e6:.2f} GB",flush=True); del b
