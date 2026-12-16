package studio.luma.camera;

/** Run on the JVM with assertions enabled. */
public class AimGuideCheck {
    private static float[] yaw(double angle) {
        float c = (float)Math.cos(angle), s = (float)Math.sin(angle);
        return new float[]{c,0,s, 0,1,0, -s,0,c};
    }

    public static void main(String[] args) {
        AimGuide a = new AimGuide();
        for (boolean front : new boolean[]{false, true}) {
            a.start(.68f,.5f,.7f,.5f,.75f,1,front,0);
            double initial = 1.46;
            double turn = Math.atan(.18) * (front ? 1 : -1);
            for (int t=0; t<=1600; t+=16) {
                double rotation = initial + turn * Math.min(t/700.0,1);
                float previous = a.x;
                a.rotation(yaw(rotation),t);
                a.advance(t);
                assert previous >= a.x && previous-a.x < .020;
                if (t < 500) assert !a.aligned;
            }
            assert a.aligned && Math.abs(a.x-.5)<.004;
            for (int t=1616; t<=3200; t+=16) {
                a.rotation(yaw(initial+turn+.001*Math.cos(t)),t);
                a.advance(t);
                assert a.aligned && Math.abs(a.x-.5)<.004;
            }
            a.rotation(yaw(initial+Math.PI),3216);
            a.advance(3216);
            assert a.outside && !a.ready() && !a.aligned;
            a.rotation(yaw(initial+turn),3232);
            a.advance(3232);
            assert a.ready() && !a.aligned;
            a.advance(6000);
            assert a.lost && !a.ready();
        }
        // Turning the rear camera up brings a target above center down.
        a.start(.5f,.35f,.5f,.35f,.75f,1,false,0);
        for (int t=0; t<=1600; t+=16) {
            double tilt = Math.atan(.15/.75) * Math.min(t/700.0,1);
            float c = (float)Math.cos(tilt), s = (float)Math.sin(tilt);
            float previous = a.y;
            a.rotation(new float[]{1,0,0, 0,c,-s, 0,s,c},t);
            a.advance(t);
            assert a.y>=previous && a.y-previous<.015;
        }
        assert a.aligned && Math.abs(a.y-.5)<.003;
        a.start(.35f,.66f,.3f,.7f,.75f,1,false,0);
        for (int i=1; i<=3; i++) {
            a.track(.88f,.91f,i*180);
            a.advance(i*180);
            assert a.x==.35f && a.y==.66f;
        }
        assert a.lost;
        checkFeedback(a);
        System.out.println("Aim checks passed");
    }

    private static void checkFeedback(AimGuide a) {
        for (int session=0; session<2; session++) {
            a.start(.5f,.5f,.5f,.5f,.75f,1,false,0);
            assert a.advance(0)==AimGuide.Feedback.NONE;
            int locks=0, confirmations=0;
            for (int t=16; t<=5600; t+=16) {
                boolean away=(t>=1000 && t<1240) || (t>=2600 && t<3900);
                a.rotation(yaw(away ? .12 : 0),t);
                AimGuide.Feedback event=a.advance(t);
                if (event==AimGuide.Feedback.LOCK) locks++;
                if (event==AimGuide.Feedback.ALIGNED) {
                    assert a.aligned;
                    confirmations++;
                }
                if (t==2400) assert a.aligned && confirmations==1;
            }
            assert locks==1 && confirmations==2;
            a.active=false;
            assert a.advance(5700)==AimGuide.Feedback.NONE;
        }
    }
}
