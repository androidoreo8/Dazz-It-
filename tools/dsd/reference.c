// Original four-second stereo reference. Quiet 440 Hz left and 660 Hz right,
// bracketed by one second of digital silence on each side.
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static void le(FILE *f, uint64_t n, int bytes) {
    for (int i=0; i<bytes; ++i) { fputc(n & 255, f); n >>= 8; }
}

static double signal_at(double t, int ch) {
    if (t<=1 || t>=3) return 0;
    double env = fmin(1,20*fmin(t-1,3-t));
    return 0.0316227766 * env * sin(2*M_PI*(ch ? 660 : 440)*t);
}

static uint32_t seed = 73;
static double noise(void) {
    seed = 1664525u * seed + 1013904223u;
    return seed / 4294967296.0 - 0.5;
}

static void dsf(int multiple) {
    int rate=44100*multiple, samples=rate*4;
    int blocks=(samples+32767)/32768;
    char name[64];
    snprintf(name,sizeof(name),"Reference-DSD%d.dsf",multiple);
    FILE *f=fopen(name,"wb");
    if (!f) exit(1);
    fputs("DSD ",f); le(f,28,8); le(f,92+blocks*8192,8); le(f,0,8);
    fputs("fmt ",f); le(f,52,8); le(f,1,4); le(f,0,4); le(f,2,4); le(f,2,4);
    le(f,rate,4); le(f,1,4); le(f,samples,8); le(f,4096,4); le(f,0,4);
    fputs("data",f); le(f,12+blocks*8192,8);
    // Fifth-order high-pass noise transfer, normalized for unit leading
    // coefficient (Butterworth poles at 0.075 of Nyquist, peak gain 1.47).
    const double a[]={-4.23802541535693, 7.2343877545327, -6.21249350338699, 2.682125465757414, -0.46548720778524827};
    const double numerator[]={-5,10,-10,5,-1};
    double e[2][5]={{0}}, shaped[2][5]={{0}};
    for (int block=0; block<blocks; block++) for(int c=0;c<2;c++) {
        for(int byte=0;byte<4096;byte++){
            unsigned bits=0;
            for(int b=0;b<8;b++){
                int i=block*32768+byte*8+b;
                if(i>=samples) break;
                double u=2*signal_at((double)i/rate,c);
                double x=u;
                for(int k=0;k<5;k++) x+=numerator[k]*e[c][k]-a[k]*shaped[c][k];
                int y=x+0.02*noise()>0 ? 1 : -1;
                if(!isfinite(x) || fabs(x)>5) exit(2);
                for(int k=4;k>0;k--){
                    e[c][k]=e[c][k-1]; shaped[c][k]=shaped[c][k-1];
                }
                e[c][0]=y-x; shaped[c][0]=y-u;
                if(y>0) bits|=1u<<b;
            }
            fputc(bits,f);
        }
    }
    if(fclose(f)) exit(1);
}

int main(void){
    for(int i=0;i<88200*4;i++) for(int c=0;c<2;c++)
        le(stdout,(int32_t)lrint(signal_at(i/88200.0,c)*8388607),3);
    for(int n=64;n<=512;n*=2) dsf(n);
    return 0;
}
