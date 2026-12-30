package dev.titor.toolkit;

import static java.lang.Math.*;

/** Reusable radix-2 FFT. Tables are immutable, each caller owns its buffers. */
final class Spectrum {
    private final double[] cosine,sine;
    private final int[] reversed;
    Spectrum(int n){
        if(n<2||Integer.bitCount(n)!=1)throw new IllegalArgumentException();
        cosine=new double[n/2];sine=new double[n/2];reversed=new int[n];
        for(int i=0;i<n/2;i++){
            double a=2*PI*i/n;
            cosine[i]=cos(a);sine[i]=sin(a);
        }
        int shift=32-Integer.numberOfTrailingZeros(n);
        for(int i=0;i<n;i++)reversed[i]=Integer.reverse(i)>>>shift;
    }

    void transform(double[] real,double[] imag,boolean inverse){
        int n=reversed.length;
        for(int i=0;i<n;i++){
            int j=reversed[i];
            if(i<j){
                double t=real[i];real[i]=real[j];real[j]=t;
                t=imag[i];imag[i]=imag[j];imag[j]=t;
            }
        }
        for(int size=2;size<=n;size*=2){
            int half=size/2,stride=n/size;
            for(int start=0;start<n;start+=size)for(int j=0;j<half;j++){
                int k=j*stride,a=start+j,b=a+half;
                double c=cosine[k],s=inverse?-sine[k]:sine[k];
                double x=real[b]*c+imag[b]*s;
                double y=imag[b]*c-real[b]*s;
                real[b]=real[a]-x;imag[b]=imag[a]-y;
                real[a]+=x;imag[a]+=y;
            }
        }
        if(inverse)for(int i=0;i<n;i++){real[i]/=n;imag[i]/=n;}
    }
}
