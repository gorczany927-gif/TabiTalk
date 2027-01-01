// LD_PRELOAD: hide i8mm and SVE, so an ARM server runs the same kernels as the phone's Cortex-A76 (dot product only)
#define _GNU_SOURCE
#include <dlfcn.h>
#include <sys/auxv.h>
unsigned long getauxval(unsigned long t){ static unsigned long (*real)(unsigned long); if(!real) real=dlsym(RTLD_NEXT,"getauxval");
 unsigned long v=real(t); if(t==16) v&=~(1UL<<22); if(t==26) v=0; return v; }
