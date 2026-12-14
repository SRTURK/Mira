// SPDX-License-Identifier: GPL-3.0-only
// JCam 10.1, matrix checks retained for Mira, 2026-12-14.
package com.prismraw.camera;

/** Only suppress a display-space placeholder when an independent camera profile exists. */
final class DngGuard {
    // XYZ->sRGB * Bradford(D50,D65) * diag(D50)
    private static final double[][] TO_RGB = {
        {3.02184513,-1.61705552,-.40478961},
        {-.94386155,1.91626123,.02760032},
        {.06938919,-.22900993,1.15962075}};
    private static final double[][] XYZ = {
        {.4124564,.3575761,.1804375},
        {.2126729,.7151522,.0721750},
        {.0193339,.1191920,.9503041}};

    private static double[][] normalized(double[][] a) {
        if (a==null || a.length!=3) return null;
        double[][] m=new double[3][3];
        for(int i=0;i<3;i++){
            if(a[i].length!=3) return null;
            double sum=a[i][0]+a[i][1]+a[i][2];
            if(!(sum>.01 && Double.isFinite(sum))) return null;
            for(int j=0;j<3;j++) m[i][j]=a[i][j]/sum;
        }
        return m;
    }
    private static double[][] multiply(double[][] a,double[][] b){
        double[][] out=new double[3][3];
        for(int y=0;y<3;y++)for(int x=0;x<3;x++)for(int k=0;k<3;k++)
            out[y][x]+=a[y][k]*b[k][x];
        return out;
    }
    private static double distance(double[][] a){
        double d=0;
        for(int i=0;i<3;i++)for(int j=0;j<3;j++)d=Math.max(d,Math.abs(a[i][j]-(i==j?1:0)));
        return d;
    }
    private static boolean placeholder(double[][] fm){
        double[][] f=normalized(fm);
        return f!=null && distance(multiply(TO_RGB,f))<.05;
    }
    private static boolean independent(double[][] cm){
        if(cm==null)return false;
        double[][] m=normalized(multiply(cm,XYZ));
        if(m==null)return false;
        double d=0;
        for(int i=0;i<3;i++){
            int j=(i+1)%3,k=(i+2)%3;
            d+=m[0][i]*(m[1][j]*m[2][k]-m[1][k]*m[2][j]);
        }
        double diff=distance(m);
        return Double.isFinite(d) && d>1e-4 && diff>.08 && diff<8;
    }
    static boolean ignore(double[][] first,double[][] second,double[][] color) {
        return placeholder(first) && placeholder(second) && independent(color);
    }
}
