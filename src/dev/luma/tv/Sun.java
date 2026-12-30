package dev.luma.tv;

/** Day or night at a place, worked out here with no network, for the theme that follows the sun: the same sums as
 *  TiVì's (ui/theme/Sun.kt there), so both change together. */
final class Sun {
    private Sun() {}
    /** The sun's height over the horizon in degrees, right to a minute or two of time. */
    static double elevation(long time,double lat,double lon){
        double d=time/86400000d+2440587.5-2451545,g=Math.toRadians(357.529+.98560028*d);
        double l=Math.toRadians(280.459+.98564736*d+1.915*Math.sin(g)+.020*Math.sin(2*g)),e=Math.toRadians(23.439);
        double ra=Math.atan2(Math.cos(e)*Math.sin(l),Math.cos(l)),dec=Math.asin(Math.sin(e)*Math.sin(l));
        double hour=Math.toRadians((18.697374558+24.06570982441908*d)%24*15+lon)-ra,la=Math.toRadians(lat);
        return Math.toDegrees(Math.asin(Math.sin(la)*Math.sin(dec)+Math.cos(la)*Math.cos(dec)*Math.cos(hour)));
    }
    /** Risen, counting the disc's rim and the air's refraction. */
    static boolean isUp(long time,double lat,double lon){return elevation(time,lat,lon)>-.833;}
}
