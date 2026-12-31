// block quantiser: symmetric 4-bit (codes 0..15, zero 8) or 8-bit (codes 0..255, zero 128), scale chosen to minimise weighted error
#include <cmath>
#include <cstdint>
#include <cstring>
#include <algorithm>
#include <vector>
extern "C" void bf16_to_f32(const uint16_t*s,float*d,int64_t n){
#pragma omp parallel for
 for(int64_t i=0;i<n;i++){uint32_t v=((uint32_t)s[i])<<16;memcpy(d+i,&v,4);} }
// w: rows x cols, imp: cols importance or null. out: rows*nb*blob, sc: rows*nb. returns mean squared error relative
extern "C" double quant(const float*w,int64_t rows,int64_t cols,int bl,int bits,const float*imp,uint8_t*out,float*sc){
 int64_t nb=cols/bl; int zero=bits==4?8:128, lo=-zero, hi=zero-1; int blob=bits==4?bl/2:bl; double E=0,W=0;
#pragma omp parallel for reduction(+:E,W)
 for(int64_t r=0;r<rows;r++){ std::vector<int>q(bl),best(bl);
  for(int64_t b=0;b<nb;b++){ const float*x=w+r*cols+b*bl; const float*im=imp?imp+b*bl:nullptr; float mx=0,ma=0,s2=0;
   for(int i=0;i<bl;i++){ if(fabsf(x[i])>ma){ma=fabsf(x[i]);mx=x[i];} s2+=x[i]*x[i]; } s2/=bl;
   if(ma<1e-12f){ sc[r*nb+b]=1e-12f; memset(out+(r*nb+b)*blob, bits==4?0x88:0x80, blob); continue; }
   float bestE=1e30f,bestS=mx/lo; int steps=bits==4?18:4;
   for(int sgn=0;sgn<2;sgn++) for(int k=-2;k<steps;k++){
     float s=(sgn?-1.f:1.f)*mx/(lo*(1.f-0.02f*k*1.0f+0.0f)); if(bits==4) s=(sgn?-1.f:1.f)*mx/(lo+0.18f*k); 
     for(int it=0;it<2;it++){ float a=0,c=0,e=0; float inv=1.f/s;
      for(int i=0;i<bl;i++){ int v=(int)lrintf(x[i]*inv); v=std::min(hi,std::max(lo,v)); q[i]=v; float wt=(im?im[i]:1.f)*sqrtf(s2+x[i]*x[i]); a+=wt*x[i]*v; c+=wt*v*v; }
      if(c>0) s=a/c; for(int i=0;i<bl;i++){float wt=(im?im[i]:1.f)*sqrtf(s2+x[i]*x[i]); float d=x[i]-s*q[i]; e+=wt*d*d;}
      if(e<bestE){bestE=e;bestS=s;best=q;} } }
   sc[r*nb+b]=bestS; uint8_t*o=out+(r*nb+b)*blob;
   if(bits==4) for(int i=0;i<bl;i+=2) o[i/2]=(uint8_t)((best[i]+8)|((best[i+1]+8)<<4)); else for(int i=0;i<bl;i++) o[i]=(uint8_t)(best[i]+128);
   for(int i=0;i<bl;i++){float d=x[i]-bestS*best[i];E+=d*d;W+=x[i]*x[i];}
 }} return E/W; }
// asymmetric 4-bit: value = s*(q-zp), q and zp 0..15. zps: rows*ceil(nb/2) bytes, low nibble first
extern "C" double quant4a(const float*w,int64_t rows,int64_t cols,int bl,const float*imp,uint8_t*out,float*sc,uint8_t*zps){
 int64_t nb=cols/bl, zb=(nb+1)/2; double E=0,W=0;
#pragma omp parallel for reduction(+:E,W)
 for(int64_t r=0;r<rows;r++){ std::vector<float>q(bl),wt(bl); std::vector<int>best(bl); memset(zps+r*zb,0x88,zb);
  for(int64_t b=0;b<nb;b++){ const float*x=w+r*cols+b*bl; const float*im=imp?imp+b*bl:nullptr; float mn=0,mxx=0,s2=0;
   for(int i=0;i<bl;i++){ mn=std::min(mn,x[i]); mxx=std::max(mxx,x[i]); s2+=x[i]*x[i]; } s2/=bl;
   if(mxx-mn<1e-12f){ sc[r*nb+b]=1e-12f; memset(out+(r*nb+b)*(bl/2),0x88,bl/2); continue; }
   for(int i=0;i<bl;i++) wt[i]=(im?im[i]:1.f)*sqrtf(s2+x[i]*x[i]);
   float bestE=1e30f,bestS=0; int bestZ=8; 
   for(int k=0;k<9;k++){ float s0=(mxx-mn)/(15.f+0.45f*k-0.5f); int z0=(int)lrintf(-mn/s0);
    for(int dz=-1;dz<=1;dz++){ int z=std::min(15,std::max(0,z0+dz)); float s=s0;
     for(int it=0;it<2;it++){ float inv=1.f/s,a=0,c=0; for(int i=0;i<bl;i++){ float v=rintf(x[i]*inv); v=std::min(15.f-z,std::max(-(float)z,v)); q[i]=v; a+=wt[i]*x[i]*v; c+=wt[i]*v*v; }
      if(c<=0) break; s=a/c; if(s<=0) break; float e=0; for(int i=0;i<bl;i++){float d=x[i]-s*q[i]; e+=wt[i]*d*d;}
      if(e<bestE){bestE=e;bestS=s;bestZ=z; for(int i=0;i<bl;i++) best[i]=(int)q[i]+z;} } } }
   sc[r*nb+b]=bestS; uint8_t&zz=zps[r*zb+b/2]; zz= b%2? (uint8_t)((zz&0x0f)|(bestZ<<4)):(uint8_t)((zz&0xf0)|bestZ);
   uint8_t*o=out+(r*nb+b)*(bl/2); for(int i=0;i<bl;i+=2) o[i/2]=(uint8_t)(best[i]|(best[i+1]<<4));
   for(int i=0;i<bl;i++){float d=x[i]-bestS*(best[i]-bestZ);E+=d*d;W+=x[i]*x[i];}
 }} return E/W; }
